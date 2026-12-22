# Group Buy Market · 自营拼团商城

个人开发的电商后端项目，包含 **12 个 Java 微服务、一个 Go API 网关和一套可复跑的压测工程**。用户可以搜索商品、选择规格、用券开团或参团，也可以普通购买。交易流程覆盖支付、成团、发货、收货和退款。

项目聚焦自营、单个 SPU 下多 SKU 直接下单的场景。没有购物车、多商家结算和跨店优惠。仓库提供后端服务与实验环境，不含商城前端。

[下单与故障恢复](#下单与故障恢复) · [网关与灰度发布](#网关与灰度发布) · [实验结果](#实验结果) · [本地复现](#本地复现)

## 从哪里开始读

| 想了解的问题 | 源码入口 | 验证方式 |
| --- | --- | --- |
| 库存、券和团位都占到了，订单服务却宕机了，怎么办？ | [下单协调器][tcc] · [租约与决策 SQL][lease] | [强杀实例、停启 Broker][faults] |
| Go 网关如何调用没有编译进网关的 Java 接口？ | [路由快照][router] · [Dubbo 调用流程][dubbo] | [动态切流与回切][traffic] |
| 商品改价后，如何防止慢查询把旧价写回缓存？ | [Redis 快照缓存][cache] | [并发回源与旧值回填对照][component] |
| 异步回调和虚拟线程分别节省了什么？ | [商品详情编排][goods] · [Dubbo 服务入口][goods-rpc] | [线程模型对照实验][threads] |

## 系统结构

Java 21 · Spring Boot 3 · Dubbo 3 · Go · Nacos · MySQL · Redis · RocketMQ · Elasticsearch · OpenTelemetry

按 DDD 限界上下文划分微服务。领域层维护聚合的行为和状态约束，应用层编排跨聚合、跨服务的用例。需要当场拿到结果的操作使用 Dubbo RPC，后续状态变更通过本地 Outbox 和 RocketMQ 传播。

| 业务范围 | 服务 | 各自负责的事实 |
| --- | --- | --- |
| 账号与身份 | [User](group-buy-market-user/) · [Auth](group-buy-market-auth/) | 用户资料、地址与账号状态，登录凭证的签发、轮换与撤销 |
| 商品与检索 | [Goods](group-buy-market-goods/) · [Search](group-buy-market-search/) · [Media](group-buy-market-media/) | 商品规格、价格及活动配置，搜索列表与排序，OSS 资源上传和访问 |
| 下单与营销 | [Order](group-buy-market-order/) · [Inventory](group-buy-market-inventory/) · [Marketing](group-buy-market-marketing/) · [GroupBuy](group-buy-market-groupbuy/) | 交易决策，SKU 库存与活动额度，抽奖与用券，团位和成团结果 |
| 支付与售后 | [Payment](group-buy-market-payment/) · [Fulfillment](group-buy-market-fulfillment/) · [Refund](group-buy-market-refund/) | 支付宝收退款结果，发货与签收状态，用户售后申请、审核与退货 |

## 下单与故障恢复

以 `POST /api/orders/create` 用券开团为例。**订单服务负责发起和协调下单 TCC**，三个参与方各自在本地事务中预留资源。等待远程调用期间，Order 不持有数据库事务。

```mermaid
sequenceDiagram
    participant C as 客户端
    participant O as Order
    participant I as Inventory
    participant M as Marketing
    participant G as GroupBuy
    participant Q as RocketMQ
    C->>O: 经网关提交 requestId、商品、券和预期金额
    O->>O: 校验报价，持久化订单号、快照和租约
    par 库存 Try
        O->>I: 预占 SKU 库存与活动额度
        I-->>O: 预占结果
    and 优惠券 Try
        O->>M: 锁定用户券
        M-->>O: 用券结果
    and 团位 Try
        O->>G: 创建队伍并占位
        G-->>O: 团号与成员标识
    end
    alt 全部成功
        O->>O: 同一事务写订单、明细、提交决策和 Outbox
        O-->>C: 返回待付款订单
    else 有明确的业务拒绝
        O->>O: 同一事务写中止决策和 Outbox
        O-->>C: 返回业务错误
    else 结果未知且无明确拒绝
        O->>O: 保留 TRYING，等待接管或超时中止
    end
    opt 已形成最终决策
        O--)Q: 异步投递订单创建结果
        Q--)I: Confirm 或 Cancel
        Q--)M: Confirm 或 Cancel
        Q--)G: Confirm 或 Cancel
    end
```

### 三个 Try 都成功，Order 在提交前宕机

这时客户端可能只收到一个 502。直接换订单号重下，上一笔预留的库存、券或最后一个团位可能正好挡住用户自己。

1. **识别同一次请求。** 客户端重试沿用 `requestId`。Order 核对用户和参数指纹，找回首次分配的 `orderId`、报价与地址快照。
2. **接管原流程。** 租约过期且仍在决策期限内时，其他实例可通过条件更新接管。新实例使用原订单号重新发起 Try，参与方复用已成功的预留。提交决策时再次校验持有者令牌，防止原实例恢复后重复决策。
3. **处理无人重试的订单。** 超过决策期限且租约失效后，[恢复任务][recovery]中止流程。若 Cancel 比 Try 先到，参与方先落取消记录，拦截迟到的预占。

可以对照阅读 [Order 本地事务][tx]、[库存预留][inventory]、[订单用券][coupon] 和 [团位预留][seat]。三个参与方都按订单号防重，各自维护资源状态机。

如果故障发生在**订单提交之后**，恢复的重点就变成了消息投递。Order 在本地事务提交后异步发送消息，收到 Broker 确认后才标记为 `SENT`。扫描任务补发到期的 `PENDING` 记录，消费端通过业务状态机处理重复投递。

### 下单成功后，谁决定能否发货

**Payment 确认钱是否到账，Order 判断交易能否继续，GroupBuy 判断团是否成立。** 普通订单付款有效后可进入待发货，拼团订单还需要等待成团。库存的下单 Confirm 只确认预留，订单进入待发货后才转为已售。

普通订单付款窗口为 15 分钟，拼团订单最多 3 分钟，且不能晚于团截止时间。支付通知可能晚到，[关单逻辑][order-app]会向 Payment 核对支付结果，[关团逻辑][team-review]会核对待付款成员。已关闭订单随后确认收款时，Order 发起系统退款。

## 网关与灰度发布

同一份网关可以按项目独立部署。仓库提供 [弹幕 WebSocket 与 Agent SSE 两套接入示例](group-buy-market-gateway/examples/README.md)，覆盖动态路径、按项目选择身份认证和 HTTP 上游、按入口灰度及限流参数热更新。

商城对外提供 HTTP API。Go 网关根据路由声明构造参数，通过 **Dubbo-go 泛化调用**访问 Java 服务，无需引入业务 API 包。HTTP 后端也可以直接接入，支持反向代理、流式响应和 WebSocket。

| 配置或组件 | 负责的决策 |
| --- | --- |
| [服务清单发布][publish] | Java 服务启动时扫描接口，每个服务发布版本对应一份不可变路由清单，登记到 Nacos 目录。 |
| [流量规则][policy] | 按服务设置默认版本、指定用户或按用户 ID 分桶灰度。单个入口可以覆盖默认目标，支持将路径逐步迁到另一个服务。 |
| [网关执行计划][plan] | 将路由和插件预先装配，在鉴权后、调用前和响应阶段执行。登录 Cookie、下单限流、支付宝表单回调等行为按接口声明。 |
| [内部 RPC 选版][rpc] | 在 Java 契约兼容的前提下，调用方复用同一份 API 包，按服务级流量规则选择并缓存对应版本的 Dubbo 引用。 |

网关校验并编译新配置后整体切换快照，已匹配的请求继续使用原快照。灰度范围覆盖网关与接入选版组件的 RPC 调用，MQ 消费者仍共享消费组，混部版本需要兼容消息格式和持久化状态。

## 读模型与登录态

- **商品详情**将 SPU、SKU 和规格缓存为一份 Redis 快照。未命中时用短期令牌限制回源，回填前用 Lua 校验令牌。商品变更提交后经 Outbox 触发失效，已失去令牌的查询无法覆盖新值。库存、拼团和优惠券通过三路并行 RPC 查询。
- **商品检索**将列表展示字段和活动价格时段写入 Elasticsearch，在分页前按查询时刻筛选和排序。[商品版本与销量版本][index]分别推进，下架后保留不可展示的版本记录，防止旧快照重新上架商品。
- **登录态**用稳定的 `loginId` 关联短期 Session 和每次刷新都会轮换的 Refresh Token。[Redis Lua 脚本][login]原子校验并更新凭证。刷新和退出并发时，退出请求可通过仍有效的旧凭证映射定位并撤销本次登录。

## 实验结果

以下是不同轮次的**单机实验记录**。发压端和服务共享一台 Apple M5、16 GiB 内存的机器，使用合成数据。各报告记录了当时的代码版本和环境，最近的搜索、下单、库存和拼团改动尚未全量复测。

| 实验条件 | 观测结果 |
| --- | --- |
| [Go 网关 → Dubbo → Java → Redis][component]，48 并发，6 个 10 秒窗口 | 预热后的商品快照短响应平均 **15,906 次/秒**，954,584 次响应校验均通过。该接口不包含完整商品详情的下游聚合。 |
| [用券开团][system]，10 并发，每种方案 3 轮，每轮 120 单 | 串行 Try 与并行 Try 的下单响应 P95 中位数分别为 **151.38 ms 和 88.30 ms**。二阶段异步确认另行对账。 |
| [缓存同时失效][component]，500 个任务读取同一商品，重复 10 轮 | 普通 Cache Aside 每轮加载商品仓储 500 次，令牌方案每轮 **1 次**。额外注入 500 ms 回源延迟时，其余 499 个请求超出等待预算。 |
| [提交前强杀 Order][system]，三个 Try 已成功 | 同请求重试由另一实例接管，订单号和报价摘要保持不变。未重试的另一单由扫描任务中止，三个分支均取消。 |
| [12 服务混合升降压][pressure]，商品详情、搜索、用户资料、订单详情及用券开团 | 实际发出的 **941 笔下单**全部通过创建和分支对账。最高档 2,013 次搜索中有 65 次返回 502，未达到计划发压速率。 |

更多记录见 [原始样本与指标](benchmarks/results/)、[Dubbo 虚拟线程对照][threads] 和 [订单指标与链路追踪](deploy/observability/order-metrics.md)。

## 本地复现

建议先运行一次用券开团，检查订单返回成功后，库存、券、团位是否也完成确认。需要 Docker Compose、JDK 21、Maven、Go 1.26.5、Python 3.9+ 和 OpenSSL。首次运行会下载依赖和镜像。

```bash
git clone https://github.com/chenzm77/group-buy-market.git
cd group-buy-market
bash benchmarks/bench original
```

`original` 使用未插桩的业务代码，启动 Go 网关、7 个核心服务和依赖组件，检查两条订单 Outbox 消息与三个 TCC 分支。脚本退出时清理本轮容器和数据卷，结果保留在启动时打印的 `benchmarks/.work/run-system-*` 目录。请勿同时启动两轮。

| 从仓库根目录执行 | 适合验证 |
| --- | --- |
| `bash benchmarks/bench core` | 并行调用对照、并发竞争、灰度切换、Broker 停机和 Order 宕机恢复 |
| `bash benchmarks/bench full` | 12 服务联调、混合流量、支付到收货、发货与退款竞争、超时释放 |
| `bash benchmarks/bench capacity` | 固定到达率升压与回落，核对完整响应、延迟和跨库业务结果 |

实验使用模拟支付渠道和合成登录态，媒体链路验证预签名，不向真实 OSS 上传。完整参数及环境限制见[复跑指南](benchmarks/system/README.md)。

**工程文档**　[消息契约](contracts/mq/README.md) · [网关实现](group-buy-market-gateway/README.md) · [Nacos](deploy/nacos/README.md) · [MySQL](deploy/mysql/README.md) · [Elasticsearch](deploy/elasticsearch/README.md) · [可观测性](deploy/observability/README.md)

[tcc]: group-buy-market-order/group-buy-market-order-app/src/main/java/com/github/chenzm77/order/app/process/OrderCreationTccProcess.java
[tx]: group-buy-market-order/group-buy-market-order-app/src/main/java/com/github/chenzm77/order/app/process/OrderCreationTxSupport.java
[lease]: group-buy-market-order/group-buy-market-order-infrastructure/src/main/resources/mybatis/mapper/OrderCreationProcessMapper.xml
[recovery]: group-buy-market-order/group-buy-market-order-trigger/src/main/java/com/github/chenzm77/order/trigger/job/OrderCreationRecoveryJob.java
[order-app]: group-buy-market-order/group-buy-market-order-app/src/main/java/com/github/chenzm77/order/app/service/OrderApplicationService.java
[inventory]: group-buy-market-inventory/group-buy-market-inventory-domain/src/main/java/com/github/chenzm77/inventory/domain/orderinventory/model/aggregate/OrderInventory.java
[coupon]: group-buy-market-marketing/group-buy-market-marketing-domain/src/main/java/com/github/chenzm77/marketing/domain/ordercoupon/model/aggregate/OrderCoupon.java
[seat]: group-buy-market-groupbuy/group-buy-market-groupbuy-domain/src/main/java/com/github/chenzm77/groupbuy/domain/reservation/model/aggregate/GroupOrderReservation.java
[team-review]: group-buy-market-groupbuy/group-buy-market-groupbuy-app/src/main/java/com/github/chenzm77/groupbuy/app/service/GroupReservationReconciliationService.java
[goods]: group-buy-market-goods/group-buy-market-goods-app/src/main/java/com/github/chenzm77/goods/app/service/GoodsApplicationService.java
[goods-rpc]: group-buy-market-goods/group-buy-market-goods-trigger/src/main/java/com/github/chenzm77/goods/trigger/rpc/GoodsServiceRpc.java
[cache]: group-buy-market-cache-support/src/main/java/com/github/chenzm77/cache/RedisSnapshotCache.java
[index]: group-buy-market-search/group-buy-market-search-infrastructure/src/main/java/com/github/chenzm77/search/infrastructure/adapter/index/SpuIndexRepositoryImpl.java
[login]: group-buy-market-auth/group-buy-market-auth-infrastructure/src/main/resources/redis/auth/
[router]: group-buy-market-gateway/internal/route/router.go
[dubbo]: group-buy-market-gateway/internal/httpapi/dubbo_pipeline.go
[plan]: group-buy-market-gateway/internal/httpapi/execution_plan.go
[publish]: group-buy-market-gateway-support/README.md
[policy]: deploy/nacos/GATEWAY-API.md
[rpc]: group-buy-market-rpc-support/src/main/java/com/github/chenzm77/rpc/traffic/VersionedDubboReferences.java
[faults]: benchmarks/system/faults.py
[traffic]: benchmarks/system/traffic.py
[component]: benchmarks/README.md
[system]: benchmarks/results/system/README.md
[pressure]: benchmarks/results/pressure/README.md
[threads]: benchmarks/results/virtual-threads/README.md
