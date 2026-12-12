# SPU 索引如何更新

Search 用一份 ES 文档展示一个 SPU。商品信息和累计销量分别由两类消息维护，销量的 `projectionVersion` 只比较销量变化的先后。

| 到达的消息 | 文档已存在 | 文档不存在 |
| --- | --- | --- |
| `ProductChanged` | 从 Goods 获取快照，局部更新名称、图片、标签、价格排期等字段，保留销量及其版本 | 用完整快照建档，包括历史累计销量和版本 |
| `ProductSalesChanged` | 只在版本更高时覆盖销量绝对值和版本。重复、过期消息不生效 | 回源 Goods，商品在架时取快照和消息中版本较高的销量建档 |

**为什么建档时允许快照带销量？** 例如商品下架前已售 100 件，Search 下架时删除文档。重新上架可能很长时间没有下一单，若等待新销量事件才写销量，列表就会漏掉这 100 件。

**并发更新怎么处理？** 商品改名时读到了销量 100、版本 8。改名写入前，一条销量消息把 ES 更新到了 103、版本 9。改名请求中的 `doc` 只含商品字段，包含 100 的完整快照只在 `upsert` 中，已有文档会保留 103。反过来，销量消息回源期间如果已有其他线程建档，ES 只执行销量脚本，不会用回源的旧商品名覆盖新名称。

两条路径都用 ES Update API，写冲突最多重试三次。商品删除或下架仍移除文档。这里解决的是商品和销量互相覆盖的问题，商品配置自身没有使用销量版本来排序。

- [事件入口](../group-buy-market-search-app/src/main/java/com/github/chenzm77/search/app/service/SearchApplicationService.java)
- [快照组装与销量补建](../group-buy-market-search-domain/src/main/java/com/github/chenzm77/search/domain/service/impl/SearchDomainServiceImpl.java)
- [ES 写入请求](../group-buy-market-search-infrastructure/src/main/java/com/github/chenzm77/search/infrastructure/adapter/index/SpuIndexRepositoryImpl.java)
