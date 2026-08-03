# Goods / Search 服务拆分 Coding 文档

## 一、拆分背景

当前 `group-buy-market-goods` 中同时承载了两类职责：

```text
1. 商品服务：SPU、SKU、规格、活动商品等写模型和商品详情查询。
2. 搜索服务：基于 Elasticsearch 的 SPU 索引读模型和关键词搜索。
```

其中 `ES spu index` 本质不是商品聚合的一部分，而是为了提升搜索体验而构建的读模型：

```text
商品库 / 活动数据 -> 构建搜索索引 -> 面向关键词搜索提供查询
```

在真实业务场景中，商品团队和搜索团队通常具有不同的开发节奏、扩展诉求和技术关注点：

```text
商品服务关注商品主数据正确性、SKU/规格/活动关联；
搜索服务关注索引结构、分词、排序、召回、过滤、搜索性能。
```

因此，将商品服务和搜索服务拆分是合理的。本项目当前搜索相关代码与商品主链路耦合不深，拆分成本较低，适合现在执行。

---

## 二、拆分目标

本次拆分目标：

```text
1. 从 group-buy-market-goods 中剥离搜索索引相关 domain / infrastructure / trigger / app 代码。
2. 新建独立 group-buy-market-search 服务。
3. 搜索服务拥有自己的 api、types、domain、infrastructure、app、trigger 模块。
4. 商品服务不再直接依赖 Elasticsearch。
5. 商品服务在商品/sku/活动变更后发布商品变更 Event。
6. 搜索服务消费商品变更 Event，调用商品服务查询商品详情，重建或删除 ES 索引。
7. 搜索 RPC 从 IGoodsService 中迁移到 ISearchService。
8. 调用方后续通过 search-api 调用搜索能力，而不是 goods-api。
```

---

## 三、拆分后的服务边界

### 1. 商品服务职责

`group-buy-market-goods` 保留：

```text
SPU 管理
SKU 管理
规格管理
活动商品管理
商品详情查询
商品变更事件发布
```

商品服务不再负责：

```text
ES Client 配置
ES 索引写入
ES 索引删除
关键词搜索
搜索排序
搜索分页
SpuIndexDoc 聚合
SpuIndexRepository
SpuIndexDomainService
SpuIndexRebuildConsumer
```

### 2. 搜索服务职责

新增 `group-buy-market-search`，负责：

```text
SPU 搜索索引读模型维护
消费商品变更事件
调用商品服务查询商品详情
构建 SpuIndexDoc
写入 / 删除 Elasticsearch 索引
提供关键词搜索 RPC
维护搜索 DTO / 搜索 API
搜索配置和 ES Client 配置
```

### 3. 商品和搜索之间的协作

目标链路：

```text
商品服务发生 SPU / SKU / 活动变更
-> goods 服务发布 ProductChangedEvent
-> search 服务消费 ProductChangedEvent
-> search 服务调用 goods-api 查询商品详情
-> search 服务重建或删除 ES spu index
```

搜索查询链路：

```text
调用方
-> search-api.ISearchService.searchProducts
-> search 服务查询 ES
-> 返回 ProductSearchResultDTO
```

---

## 四、Event / Command 契约规则

本次拆分继续采用项目统一的 MQ 契约分野：

```text
Event：已经发生的业务事实，由事实发生方定义。
Command：要求目标服务执行动作，由命令处理方 / 能力提供方定义。
DTO：RPC / 查询入参出参，不作为 MQ 消息默认命名。
```

本次使用 Event，不使用 Command。

原因：

```text
商品服务不是命令搜索服务“必须立即重建索引”，而是对外发布“商品相关数据已经变化”这一事实。
搜索服务作为读模型维护方，自主消费该事实并决定如何更新索引。
```

因此消息定义为：

```text
ProductChangedEvent
```

定义位置：

```text
group-buy-market-goods-api/api.event/ProductChangedEvent.java
```

事实发生方：

```text
goods 服务
```

消费者：

```text
search 服务
```

---

## 五、新增 search 服务模块结构

在项目根目录新增：

```text
group-buy-market-search
├── pom.xml
├── group-buy-market-search-api
├── group-buy-market-search-types
├── group-buy-market-search-domain
├── group-buy-market-search-infrastructure
├── group-buy-market-search-app
└── group-buy-market-search-trigger
```

模块职责：

```text
search-api：搜索 RPC 接口、搜索请求响应 DTO。
search-types：搜索服务常量、异常、响应码、枚举。
search-domain：搜索索引读模型、搜索领域服务、索引仓储接口、商品 ACL 接口。
search-infrastructure：Elasticsearch 实现、商品服务 Dubbo ACL 实现、MQ publisher 如需要。
search-app：SearchApplicationService、配置类、启动类。
search-trigger：Dubbo RPC 实现、MQ Consumer。
```

---

## 六、search-api 设计

### 1. 新增 ISearchService

路径：

```text
group-buy-market-search/group-buy-market-search-api/src/main/java/com/github/chenzm77/search/api/ISearchService.java
```

接口：

```text
ProductSearchResultDTO searchProducts(ProductSearchRequestDTO request);
```

### 2. 迁移搜索 DTO

从 `goods-api/dto` 迁移或复制到 `search-api/dto`：

```text
ProductSearchRequestDTO
ProductSearchResultDTO
ProductItemDTO
```

目标路径：

```text
group-buy-market-search-api/src/main/java/com/github/chenzm77/search/api/dto
```

包名改为：

```text
com.github.chenzm77.search.api.dto
```

### 3. goods-api 中搜索接口处理

`IGoodsService` 中当前有：

```text
ProductSearchResultDTO searchProducts(ProductSearchRequestDTO request);
```

拆分后建议删除。

如果担心调用方暂时未迁移，可以短期保留并标记废弃：

```text
@Deprecated
ProductSearchResultDTO searchProducts(ProductSearchRequestDTO request);
```

但推荐目标是：

```text
搜索能力只从 search-api 暴露。
商品服务不再提供 searchProducts。
```

---

## 七、goods-api 新增事件契约

新增：

```text
group-buy-market-goods-api/src/main/java/com/github/chenzm77/goods/api/event/ProductChangedEvent.java
```

字段建议：

```text
eventId
spuId
changeType
occurredAt
```

`changeType` 建议取值：

```text
SPU_CREATED
SPU_UPDATED
SPU_DELETED
SKU_CREATED
SKU_UPDATED
SKU_DELETED
ACTIVITY_CREATED
ACTIVITY_UPDATED
ACTIVITY_DELETED
ACTIVITY_ITEM_CREATED
ACTIVITY_ITEM_UPDATED
ACTIVITY_ITEM_DELETED
```

说明：

```text
spuId 是搜索服务重建索引的主键。
changeType 用于搜索服务判断是重建索引还是删除索引。
```

如果 `SPU_DELETED`，搜索服务应删除 ES index doc。

---

## 八、goods 服务改造

### 1. 移除搜索 domain

从 goods-domain 中移除或废弃：

```text
goods-domain/domain/index/model/aggregate/SpuIndexDoc.java
goods-domain/domain/index/repository/SpuIndexRepository.java
goods-domain/domain/index/service/SpuIndexDomainService.java
goods-domain/domain/index/service/impl/SpuIndexDomainServiceImpl.java
```

这些迁移到 search-domain。

### 2. 移除 ES infrastructure

从 goods-infrastructure 中移除或迁移：

```text
goods-infrastructure/adapter/index/SpuIndexRepositoryImpl.java
```

迁移到：

```text
search-infrastructure/adapter/index/SpuIndexRepositoryImpl.java
```

### 3. 移除搜索配置

从 goods-app 中移除或迁移：

```text
goods-app/config/ElasticsearchClientConfig.java
goods-app/config/GoodsSearchProperties.java
```

迁移到：

```text
search-app/config/ElasticsearchClientConfig.java
search-app/config/SearchProperties.java
```

### 4. 移除搜索 MQ Consumer

从 goods-trigger 中移除：

```text
goods-trigger/mq/SpuIndexRebuildConsumer.java
```

搜索服务新增自己的 consumer：

```text
search-trigger/mq/ProductChangedConsumer.java
```

### 5. GoodsApplicationService 调整

当前 `GoodsApplicationService` 直接依赖：

```text
SpuIndexDomainService
DomainEventPublisher
SpuIndexRebuildEvent
SpuIndexRepository.SearchResult
SpuIndexDoc
```

目标：

```text
1. 删除 SpuIndexDomainService 注入。
2. 删除 searchProducts 方法。
3. 删除 rebuildProductIndex 方法。
4. 删除 toProductItems 方法。
5. 所有商品/sku/活动变更后，发布 ProductChangedEvent。
6. 不再调用任何 ES 相关仓储。
```

原：

```text
publishSpuIndexRebuildEvent(spuId, reason)
```

目标：

```text
publishProductChangedEvent(spuId, changeType)
```

### 6. ProductDomainServiceImpl 调整

当前 `ProductDomainServiceImpl` 中有：

```text
ActivityRepository activityRepository
SpuIndexRepository spuIndexRepository
rebuildProductIndex(Long spuId)
calculateMinPrice
calculateActivityMinPrice
calculateSortPrice
```

目标：

```text
1. 删除 SpuIndexRepository 注入。
2. 删除 rebuildProductIndex。
3. 删除和 SpuIndexDoc 构建相关的私有方法。
4. deleteSpu 只删除商品主数据，不再直接删除 ES index。
5. ES 删除由 search 服务消费 ProductChangedEvent(SPU_DELETED) 完成。
```

注意：

```text
商品服务 domain 不应依赖搜索读模型。
```

### 7. IGoodsService 调整

删除或废弃：

```text
searchProducts(ProductSearchRequestDTO request)
```

同时移除 goods-api 中搜索 DTO，或保留过渡但标记废弃。

---

## 九、search 服务 domain 设计

### 1. SpuIndexDoc

迁移到：

```text
search-domain/src/main/java/com/github/chenzm77/search/domain/index/model/aggregate/SpuIndexDoc.java
```

包名改为：

```text
com.github.chenzm77.search.domain.index.model.aggregate
```

字段可以沿用当前：

```text
spuId
spuName
tags
mainImage
minPrice
activityMinPrice
sortPrice
sales
activityStatus
createTime
```

### 2. SpuIndexRepository

迁移到：

```text
search-domain/src/main/java/com/github/chenzm77/search/domain/index/repository/SpuIndexRepository.java
```

保留能力：

```text
save(SpuIndexDoc doc)
delete(Long spuId)
search(keyword, queryType, page)
```

### 3. SearchDomainService

新增或由原 `SpuIndexDomainService` 改名：

```text
SearchDomainService
```

建议方法：

```text
SpuIndexRepository.SearchResult search(String keyword, String queryType, Integer page);
void rebuildSpuIndex(Long spuId);
void deleteSpuIndex(Long spuId);
```

### 4. GoodsProvider ACL

search-domain 定义 ACL：

```text
GoodsProvider
```

职责：

```text
调用 goods-api 查询商品详情。
```

接口建议：

```text
ProductDetail getProductDetail(Long spuId);
```

可以内部定义搜索服务自己的 `ProductDetail` 对象，避免 search-domain 直接使用 goods-api DTO。

search-infrastructure 实现：

```text
GoodsProviderImpl
```

通过 Dubbo 调用：

```text
goods-api.IGoodsService.queryProductDetail
```

---

## 十、search 服务索引构建逻辑

搜索服务消费 `ProductChangedEvent` 后：

```text
if changeType == SPU_DELETED:
    spuIndexRepository.delete(spuId)
else:
    productDetail = goodsProvider.getProductDetail(spuId)
    if productDetail 不存在或不可搜索:
        spuIndexRepository.delete(spuId)
    else:
        doc = buildSpuIndexDoc(productDetail)
        spuIndexRepository.save(doc)
```

`buildSpuIndexDoc` 逻辑从当前 `ProductDomainServiceImpl.rebuildProductIndex` 迁移：

```text
minPrice = enabled sku 最小价格
activityMinPrice = 当前有效活动 item 最小活动价
sortPrice = min(minPrice, activityMinPrice)
activityStatus = 当前有有效活动 ? 1 : 0
```

注意：

```text
搜索服务构建的是读模型，不改变商品主数据。
```

---

## 十一、search-infrastructure 设计

### 1. Elasticsearch 实现迁移

迁移：

```text
goods-infrastructure/adapter/index/SpuIndexRepositoryImpl.java
```

到：

```text
search-infrastructure/adapter/index/SpuIndexRepositoryImpl.java
```

修改包名和 import：

```text
com.github.chenzm77.search.infrastructure.adapter.index
com.github.chenzm77.search.domain.index.model.aggregate.SpuIndexDoc
com.github.chenzm77.search.domain.index.repository.SpuIndexRepository
com.github.chenzm77.search.types.common.Constants
com.github.chenzm77.search.types.enums.ProductQueryType
com.github.chenzm77.search.types.enums.ResponseCode
com.github.chenzm77.search.types.exception.AppException
```

### 2. 搜索配置迁移

迁移：

```text
ElasticsearchClientConfig
GoodsSearchProperties
```

到：

```text
search-app/config
```

`GoodsSearchProperties` 建议改名：

```text
SearchProperties
```

配置前缀可从：

```text
goods.search
```

改为：

```text
search.elasticsearch
search.page-size
```

如果想减少配置改动，第一阶段可保留旧配置前缀，但类名应迁到 search 服务。

---

## 十二、search-trigger 设计

### 1. SearchServiceRpc

新增：

```text
search-trigger/rpc/SearchServiceRpc.java
```

实现：

```text
ISearchService
```

方法：

```text
searchProducts(ProductSearchRequestDTO request)
```

调用：

```text
SearchApplicationService.searchProducts(request)
```

### 2. ProductChangedConsumer

新增：

```text
search-trigger/mq/ProductChangedConsumer.java
```

消费：

```text
goods-api/api.event.ProductChangedEvent
```

逻辑：

```text
1. 接收 ProductChangedEvent。
2. 如果 changeType 是 SPU_DELETED，则调用 searchApplicationService.deleteSpuIndex(spuId)。
3. 否则调用 searchApplicationService.rebuildSpuIndex(spuId)。
4. 消费幂等：同一个 spuId 重建多次可接受。
```

---

## 十三、search-app 设计

### 1. SearchApplicationService

新增：

```text
search-app/service/SearchApplicationService.java
```

职责：

```text
1. 搜索 RPC 入参 DTO 转换。
2. 调 SearchDomainService.search。
3. 将 SpuIndexDoc 转为 ProductItemDTO。
4. 处理 ProductChangedEvent 触发的索引重建/删除。
```

方法建议：

```text
ProductSearchResultDTO searchProducts(ProductSearchRequestDTO request);
void handleProductChanged(ProductChangedEvent event);
void rebuildSpuIndex(Long spuId);
void deleteSpuIndex(Long spuId);
```

---

## 十四、Maven / 父工程调整

### 1. 根 pom 增加 search 模块

如果项目根 pom 管理模块，需要新增：

```text
<module>group-buy-market-search</module>
```

### 2. search 服务 pom

`group-buy-market-search/pom.xml` 应包含子模块：

```text
search-api
search-types
search-domain
search-infrastructure
search-app
search-trigger
```

### 3. search 模块依赖

建议依赖方向：

```text
search-trigger -> search-api, search-app, goods-api
search-app -> search-api, search-domain, goods-api
search-domain -> search-types
search-infrastructure -> search-domain, search-types, goods-api, Elasticsearch client, Dubbo
```

注意：

```text
search-domain 不要直接依赖 goods-api DTO。
如果短期为了降低改造成本依赖 goods-api DTO，也要标记为过渡，最终通过 GoodsProvider 内部模型隔离。
```

### 4. goods 模块移除 ES 依赖

拆分完成后，goods 服务不应再需要：

```text
Elasticsearch Java Client
ES 配置
SpuIndexRepositoryImpl
```

如 pom 中有只为搜索服务使用的 ES 依赖，应迁移到 search 服务。

---

## 十五、调用方适配

当前调用商品搜索的地方需要从：

```text
goods-api.IGoodsService.searchProducts
```

改为：

```text
search-api.ISearchService.searchProducts
```

需要全项目搜索：

```text
searchProducts(
ProductSearchRequestDTO
ProductSearchResultDTO
ProductItemDTO
```

然后把搜索调用方 import 从 goods-api 调整到 search-api。

如果当前只有网关或前端 BFF 调搜索，则只改对应调用处。

---

## 十六、Topic 建议

建议新增商品事件 topic：

```text
Topic: goods.event.topic
Tag: ProductChanged
Message: ProductChangedEvent
```

如果当前已有：

```text
spu.index.rebuild
```

可以过渡使用，但推荐改为更业务化的：

```text
goods.event.topic + ProductChanged
```

因为搜索服务不应该要求商品服务发布“重建索引”这种搜索侧动作，而应该消费“商品已变化”这个业务事实。

---

## 十七、幂等与一致性要求

### 1. 商品变更事件幂等

搜索服务消费 `ProductChangedEvent` 时，以 `spuId` 作为天然幂等键：

```text
重复重建同一个 spuId 的索引可以接受。
重复删除同一个 spuId 的索引可以接受。
```

### 2. 删除事件处理

如果商品被删除或不可搜索：

```text
删除 ES 索引文档。
```

如果重建时商品服务查询不到商品：

```text
删除 ES 索引文档或忽略，推荐删除。
```

### 3. 事务一致性

商品服务在事务中修改商品主数据后发布 `ProductChangedEvent`。短期可以直接发布 MQ，但要知道存在事务一致性风险。

长期可演进：

```text
商品变更事务内写 outbox_event
异步 publisher 投递 ProductChangedEvent
搜索服务消费重建索引
```

本次拆分不要求引入 outbox。

---

## 十八、推荐实施顺序

### 阶段一：创建 search 服务骨架

```text
1. 新建 group-buy-market-search 聚合模块。
2. 新建 search-api、search-types、search-domain、search-infrastructure、search-app、search-trigger。
3. 配置 Maven 父子模块和依赖。
4. 新增 SearchApplication 启动类。
```

### 阶段二：迁移搜索 API 和 DTO

```text
1. 从 goods-api 迁移 ProductSearchRequestDTO。
2. 从 goods-api 迁移 ProductSearchResultDTO。
3. 从 goods-api 迁移 ProductItemDTO。
4. 新增 search-api.ISearchService。
5. goods-api.IGoodsService 删除或废弃 searchProducts。
```

### 阶段三：迁移搜索 domain / infrastructure

```text
1. 迁移 SpuIndexDoc 到 search-domain。
2. 迁移 SpuIndexRepository 到 search-domain。
3. 迁移 SpuIndexRepositoryImpl 到 search-infrastructure。
4. 迁移 ElasticsearchClientConfig 到 search-app/config。
5. 迁移 GoodsSearchProperties 并改名 SearchProperties。
6. 迁移 ProductQueryType、ES 常量、搜索相关 ResponseCode 到 search-types。
```

### 阶段四：实现搜索应用服务和 RPC

```text
1. 新增 SearchDomainService。
2. 新增 SearchApplicationService。
3. 新增 SearchServiceRpc。
4. searchProducts 走 search 服务查询 ES。
```

### 阶段五：商品变更事件改造

```text
1. goods-api 新增 api.event.ProductChangedEvent。
2. goods 服务商品/sku/活动变更后发布 ProductChangedEvent。
3. 替换 SpuIndexRebuildEvent。
4. 删除 goods-domain/event/SpuIndexRebuildEvent。
5. 删除 goods-trigger/mq/SpuIndexRebuildConsumer。
```

### 阶段六：搜索服务消费商品事件

```text
1. search-trigger 新增 ProductChangedConsumer。
2. 消费 goods-api/api.event.ProductChangedEvent。
3. SPU_DELETED 删除索引。
4. 其他变更调用 goods-api 查询详情并重建索引。
```

### 阶段七：清理 goods 搜索残留

```text
1. GoodsApplicationService 删除 searchProducts。
2. GoodsApplicationService 删除 rebuildProductIndex。
3. ProductDomainServiceImpl 删除 SpuIndexRepository 依赖。
4. ProductDomainServiceImpl 删除 rebuildProductIndex。
5. goods pom 移除 ES 依赖。
6. goods 服务不再出现 domain.index 包。
```

### 阶段八：调用方切换和编译验证

```text
1. 全项目搜索 searchProducts 调用。
2. 调用方从 goods-api 改为 search-api。
3. 编译 goods 服务。
4. 编译 search 服务。
5. 编译调用方服务。
```

---

## 十九、不在本次处理的事项

本次拆分不做：

```text
1. 不优化 ES 分词器。
2. 不设计复杂召回策略。
3. 不引入搜索推荐系统。
4. 不引入搜索热词。
5. 不引入 outbox。
6. 不重构商品详情查询。
7. 不修改商品主表结构。
8. 不拆分活动服务。
```

---

## 二十、最终验收标准

```text
[ ] 新增 group-buy-market-search 服务。
[ ] search-api 存在 ISearchService。
[ ] search-api 存在 ProductSearchRequestDTO / ProductSearchResultDTO / ProductItemDTO。
[ ] search-domain 存在 SpuIndexDoc。
[ ] search-domain 存在 SpuIndexRepository。
[ ] search-infrastructure 存在 SpuIndexRepositoryImpl。
[ ] search-app 存在 SearchApplicationService。
[ ] search-trigger 存在 SearchServiceRpc。
[ ] search-trigger 存在 ProductChangedConsumer。
[ ] goods-api 存在 ProductChangedEvent。
[ ] goods 服务发布 ProductChangedEvent。
[ ] search 服务消费 ProductChangedEvent 并重建/删除 ES 索引。
[ ] goods 服务不再包含 domain.index 包。
[ ] goods 服务不再包含 SpuIndexRepositoryImpl。
[ ] goods 服务不再包含 ElasticsearchClientConfig / GoodsSearchProperties。
[ ] GoodsApplicationService 不再提供 searchProducts。
[ ] ProductDomainServiceImpl 不再依赖 SpuIndexRepository。
[ ] IGoodsService 不再作为搜索 RPC 入口，或 searchProducts 已标记 Deprecated。
[ ] 调用搜索的服务改为依赖 search-api。
[ ] goods 服务编译通过。
[ ] search 服务编译通过。
[ ] 全项目相关调用方编译通过。
```

---

## 二十一、给 AI 的执行提示词

可以直接将以下提示词喂给 AI 执行本次拆分：

```text
请根据《Goods / Search 服务拆分 Coding 文档》将 group-buy-market-goods 中的搜索能力拆分为独立 group-buy-market-search 服务。

业务判断：
1. ES 中的 spu index 是搜索读模型，不属于商品聚合。
2. 商品服务负责商品主数据和商品详情。
3. 搜索服务负责 ES 索引维护和关键词搜索。
4. 商品服务和搜索服务应独立演进。

消息契约规则：
1. Event 表示已经发生的业务事实，由事实发生方定义。
2. Command 表示要求目标服务执行动作，由命令处理方定义。
3. DTO 只用于 RPC/查询入参出参。
4. 本次使用 ProductChangedEvent，不使用 RebuildIndexCommand。

具体改造：
1. 新建 group-buy-market-search 聚合模块，包含 search-api、search-types、search-domain、search-infrastructure、search-app、search-trigger。
2. 从 goods-api 迁移 ProductSearchRequestDTO、ProductSearchResultDTO、ProductItemDTO 到 search-api。
3. 新增 search-api.ISearchService，提供 searchProducts。
4. 从 goods-domain 迁移 SpuIndexDoc、SpuIndexRepository、SpuIndexDomainService 到 search-domain，并按 search 包名重命名。
5. 从 goods-infrastructure 迁移 SpuIndexRepositoryImpl 到 search-infrastructure。
6. 从 goods-app/config 迁移 ElasticsearchClientConfig、GoodsSearchProperties 到 search-app/config，GoodsSearchProperties 改名 SearchProperties。
7. search 服务新增 GoodsProvider ACL，通过 goods-api.IGoodsService.queryProductDetail 查询商品详情。
8. search 服务消费 goods-api/api.event.ProductChangedEvent，重建或删除 ES 索引。
9. goods-api 新增 ProductChangedEvent，表示商品/sku/活动数据发生变化。
10. goods 服务在 SPU、SKU、Activity、ActivityItem 创建/更新/删除后发布 ProductChangedEvent。
11. 删除 goods 服务中的 SpuIndexRebuildEvent 和 SpuIndexRebuildConsumer。
12. GoodsApplicationService 删除 searchProducts、rebuildProductIndex 和 ES 读模型转换逻辑。
13. ProductDomainServiceImpl 删除 SpuIndexRepository 依赖和 rebuildProductIndex 逻辑。
14. IGoodsService 删除 searchProducts，或短期标记 Deprecated。
15. 全项目调用 searchProducts 的地方改为依赖 search-api.ISearchService。
16. 检查 goods、search 以及调用方 Maven 依赖和编译错误。

范围限制：
1. 不优化 ES 分词。
2. 不设计复杂搜索排序。
3. 不引入推荐系统。
4. 不引入 outbox。
5. 不修改商品主表结构。
6. 不拆分活动服务。
```
