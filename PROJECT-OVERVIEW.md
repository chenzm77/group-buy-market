# group-buy-market 项目全貌

> 本文档是给新接手的大模型（如 Codex + GPT）快速建立项目全局认知的 onboarding 文档。
> 基于全项目代码扫描 + 路径下所有 md 文档（coding 文档、评审意见、架构规范）提炼而成。
> 撰写时间：2026-08-06。**代码优先**：文档与代码冲突时以代码为准，文档中标出的"待决项"需你后续处理。
> 异常契约于 2026-10-13 同步为公共 AppException；其余历史内容未在本次全量同步，仍须以当前代码核对。异常机制的最新说明见 `group-buy-market-common/README.md`。
> 2026-10-14：十二个服务已接入网关接口注解、ApplicationReadyEvent 扫描和 Nacos 完整快照发布。公共运行设施在普通 JAR `group-buy-market-gateway-support`，common 保持纯契约；共 46 条对外路由，Inventory/Groupbuy 保持内部 RPC。注册失败记录日志不阻止业务启动，网关本身尚未开发。机制和完整路由见 `deploy/nacos/GATEWAY-API.md`。

---

## 1. 项目定位

**自营拼团电商平台**（唯品会式自营特卖能力 + 拼多多式拼团转化链路，B2C）。

- **平台是唯一商家**：负责商品采购 / 上架 / 定价 / 活动配置 / 履约 / 售后。
- **明确不做**：商家入驻、店铺体系、购物车、跨店满减、复杂促销、多商品订单、多包裹履约、部分退款。
- **业务硬约束**：一个订单只含一个 SKU；只支持整单退；无购物车、无确认页（详情页浮层选 SKU 后直接下单支付）。
- **拼团是核心玩法且深度侵入状态机**：拼团会侵入订单、库存、支付、履约、退单的状态机；普通订单可视为拼团订单的子集（无活动限额、无团/团成员、无 WAIT_GROUP 阶段）。

### 核心业务链路

```
普通：下单锁库存 → 创建订单 → 支付成功 → WAIT_SHIP → 确认扣减库存 → 创建履约单 → 发货 → 到货 → 收货 → 售后
拼团：下单锁库存+占团位 → 创建订单 → 支付成功 → WAIT_GROUP → 团成功 → WAIT_SHIP →（同普通单）→ 售后
```

**统一点**：无论普通还是拼团订单，进入 `WAIT_SHIP` 后统一调用库存 `confirm` 并统一创建履约单。

---

## 2. 技术栈

| 组件 | 版本/方案 |
|------|-----------|
| Java | 8（各服务 POM `<java.version>1.8`；根 POM 用 17 编译） |
| Spring Boot | 2.7.12 |
| Dubbo | 2.7.23（ZooKeeper 注册中心） |
| RocketMQ | rocketmq-spring-boot-starter 2.2.3 |
| ORM | MyBatis（mapper XML）+ MySQL 8 |
| 缓存 | Redis（Redisson 3.26.0） |
| 搜索 | Elasticsearch 8.11.4（仅 search 服务） |
| 支付 | 支付宝沙箱电脑网站支付（异步 notify 回调为准） |
| 构建 | Maven 多模块，`com.github.chenzm77` groupId，服务按发布号构建，Java API 契约在各自的 POM 中独立定版 |

---

## 3. 架构风格：DDD 六模块分层

每个服务的源码按 `{service}-{api|types|domain|infrastructure|app|trigger}` 六个模块组织。API 模块的 Maven 制品名和 Java 包名保持稳定，制品坐标中的 version 表示 Java 契约版本。[服务发布号与 RPC 契约共存约定](服务发布号与RPC契约共存约定.md)

```
包路径模板：com.github.chenzm77.{service}.{api|types|domain|infrastructure|app|trigger}
```

**依赖方向**：`trigger → app → domain ← infrastructure`；`api`、`types` 为共享底座。

| 层 | 职责 | 禁止 |
|---|---|---|
| **domain** | 聚合根、实体、值对象、领域服务、Repository 接口、ACL 接口、领域事件 | 依赖 api DTO / Mapper / PO / Dubbo API / RedisTemplate / RocketMQTemplate / 外部服务 DTO |
| **app** | 用例编排、事务边界、DTO↔Domain 转换、调 DomainService、发跨服务消息 | 承载复杂领域判断、直连 Mapper/Redis/第三方 SDK |
| **infrastructure** | Repository/ACL 实现、DAO/Mapper、PO 转换、MQ Publisher、Redis/ES/MyBatis/支付宝 SDK 适配 | 写业务规则 |
| **trigger** | Dubbo provider、MQ consumer、HTTP、定时任务；参数接收、上下文读取、异常透出 | 写业务规则；越过 app 直调 domain/infrastructure |
| **api** | RPC 接口 + DTO + Event/Command 契约 | 依赖 domain/application/infrastructure |
| **types** | Constants、服务自己的 ResponseCode、业务枚举；依赖 common 获取公共 AppException / ErrorCategory | 不依赖其他服务的实现层 |

### Domain Service 职责规则（关键规范，用户明确要求）

- **聚合包内 domain service**（如 `domain/product/service/`）：实现**单聚合**能完成的业务逻辑，以及 Repository / 防腐层调用。
- **跨聚合统领 domain service**（`domain/service/` 根包下）：专门负责**跨聚合业务编排**。
- **application service 不做跨聚合编排**，只做委托 + DTO 转换 + 事务边界。
- 例：goods 的 `GoodsDomainService.queryProductDetail` 编排 Spu + Activity + ACL(拼团统计)，`GoodsApplicationService` 只调用它再转 DTO；search 的 `SearchDomainService` 编排 GoodsProvider + SpuIndexRepository，app 只委托。

### 实体建模规则：资源实体 vs 状态机实体

| 维度 | 资源计数器型 | 状态机型 |
|---|---|---|
| 核心复杂度 | 高并发数量变更、CAS 条件 | 状态流转、幂等、非法状态 |
| 建模 | **薄实体 + Repository 暴露动作**，规则落在 DB 原子 CAS SQL | **充血实体**，状态流转封装在对象内部 |
| 例子 | Stock、ActivityQuota（不做充血） | Order、OrderInventory、GroupTeam、PaymentOrder、RefundOrder、FulfillmentOrder |

---

## 4. 服务清单与职责边界（10 个服务）

| 服务 | 核心模型 | 一句话职责 |
|------|---------|-----------|
| **user** | User、Address | 用户档案与收货地址管理（纯 CRUD，无状态机、无 MQ） |
| **auth** | AuthSession、RefreshToken、UserPrincipal | 验证码、手机号验证码登录（内部自动注册用户）、刷新/登出会话 |
| **goods** | Spu、Sku、SpecKey/Value、Activity、ActivityItem | 商品主数据 + 规格 + 活动基础配置 + 商品详情聚合 + 发布商品变更事件 |
| **search** | SpuIndexDoc | ES 搜索读模型维护；消费商品变更事件重建/删除索引；提供搜索 RPC |
| **inventory** | Stock、ActivityQuota、OrderInventory | SKU 库存 + 活动限额双重锁定，订单库存行为状态主权方（纯消费者，被动响应） |
| **groupbuy** | GroupTeam、TeamMember、ActivityStats、TeamRanking | 拼团团/成员生命周期（事实源）；对外零 RPC，与 order 全走 MQ |
| **order** | Order | 订单状态机主权方 + **正向链路主编排者**（同步 RPC 编排库存/占团/校验，MQ 通知下游） |
| **payment** | PaymentOrder、PaymentRecord | 创建支付单、支付宝 pagePay、收异步回调、标记支付成功、资金退款 |
| **fulfillment** | FulfillmentOrder、Shipment | 履约单创建/发货/到货/收货/查询（创建、收货已改 MQ Command） |
| **refund** | RefundOrder、RefundRecord | 退款单状态机主权方；资金退款通过 MQ 委托 payment |

### 限界上下文映射

同一词跨服务含义分裂，因此拆成独立服务（服务是限界上下文的物理实现）：
- goods 里"活动"是**基础配置**，groupbuy 里"活动"是**拼团运行态**；
- goods 里 SKU 是**可售卖单元**，inventory 里只是**库存维度 ID**，order 里是**历史交易快照**；
- 跨服务不共享领域模型，跨服务调用必须走**防腐层（ACL）**：domain 定义接口，infrastructure 做 Dubbo 适配。

---

## 5. 服务间依赖矩阵

| 服务 | 依赖的其他服务 api | 用途 |
|------|-------------------|------|
| order | inventory-api、groupbuy-api、goods-api | 锁库存/占团位/下单前商品校验（同步 RPC） |
| order | fulfillment-api | 消费履约发货/到货事件（MQ） |
| auth | user-api | 登录查用户、首次登录自动注册 |
| goods | groupbuy-api | 商品详情页拼团统计（ACL，不可用降级） |
| payment | order-api | 创建支付单时查订单金额/用户/状态 |
| fulfillment | order-api | 发货时查订单收货地址/状态 |
| search | goods-api | 拉商品详情写索引 |
| user / inventory / groupbuy | — | 无出站依赖（纯 provider / 被动方） |

> refund 的 POM 声明了 order-api/payment-api/inventory-api/groupbuy-api/fulfillment-api，但 v2.0 后已改 MQ 异步，代码中这些 api 实际未 import（遗留声明）。

---

## 6. 各服务领域模型与状态机

### 6.1 order —— 订单状态机（12 状态，核心）

```
创建：CREATED
支付成功：CREATED →（拼团）WAIT_GROUP |（普通）WAIT_SHIP
拼团：WAIT_GROUP → WAIT_SHIP（成团）
超时关团：CREATED → CANCELLED；WAIT_GROUP → CLOSED
履约：WAIT_SHIP → SHIPPED → ARRIVED → RECEIVED
取消：CREATED → CANCELLED
发货前售后获准：WAIT_SHIP → CLOSED
售后进度和系统退款进度各自记录
```

聚合方法均含 `mustBe(前置状态)` 校验 + `assertOwner` 归属校验。落库用 `Repository.casUpdateStatus(from, to)` 双状态 CAS。

订单领域服务 `OrderDomainService` 位于 `domain.order.service`，负责订单归属校验与订单状态流转。

下单由应用层的 `OrderCreationTccProcess` 编排。它通过 `app.acl` 向 Goods 取价、向 Inventory 预留库存，有券时向 Marketing 试算并预留优惠券，拼团单还向 GroupBuy 预留团位。必需的预留全部成功后，Order 在同一个本地事务中保存订单、创建决定和 Outbox 消息。

### 6.2 inventory —— OrderInventory 状态机（7 状态，充血聚合根样例）

```
LOCK_PROCESSING → LOCKED → CONFIRMED → REFUNDED
                 → COMPENSATED（幽灵锁单超时）
                 → FAILED
        LOCKED → RELEASED（CONFIRMED 不可释放，只能退款）
```

- 业务动作方法返回 boolean：`true`=真实状态变化才落库/改资源计数，`false`=幂等命中。
- `StockDomainService`（跨聚合）编排 **OrderInventory**（状态机）+ **Stock** / **ActivityQuota**（资源计数器 CAS）。
- **关键**：confirm/release/refund 只信 orderId/refundId，skuId/activityId/quantity 一律从 OrderInventory 本地取，**不信任 MQ 携带的库存字段**。
- 幽灵补偿 `compensateGhostLocks` 只扫 `LOCK_PROCESSING` 超时记录，不碰 `LOCKED`。

### 6.3 groupbuy —— GroupTeam + TeamMember 状态机

**GroupTeam**：`WAIT_LEADER_ORDER → FORMING → SUCCESS / FAILED_TIMEOUT / CANCELED`
- `occupySeat()` 前置校验 `lockedCount < targetCount`（否则 TEAM_FULL）
- `memberPaid()` 满员即 `SUCCESS`

**TeamMember**：`PENDING_ORDER → WAIT_PAY → GROUPING → GROUP_SUCCESS`，旁支 `CANCELED / REFUNDED`；role=LEADER/MEMBER

**CQRS 读模型**（事件驱动投影，允许最终一致）：
- `ActivityStats`：successTeamCount / activeTeamCount / successMemberCount / joinedMemberCount，由 Team 系列事件投影
- `TeamRankingRepository`（Redis ZSet）：可参团团排名，score=还差支付人数

**`GroupBuyDomainService`**（跨聚合）：occupyTeamSeat（开团/参团）、bindOrder、memberPaid（成团判断）、cancelMember、refundMember、closeTimeoutTeam（**终态关团，按成员状态分流**，发 TeamClosedEvent 携带 cancelOrderIds/refundOrderIds）、serveForShopDetail（读模型优先）。

### 6.4 payment —— PaymentOrder 状态机

```
INIT → PAYING → SUCCESS → REFUNDING → REFUNDED
              → FAILED / CLOSED
```

- `success()` 已 SUCCESS 幂等；`refunded()` 已 REFUNDED 幂等。
- `PayNotifyResult{paymentOrder, statusChanged}`：只有真实 `PAYING→SUCCESS` 才发 PaymentSuccessEvent，重复回调只返回 success 不发 MQ。
- 回调验签 + 校验 out_trade_no/trade_no/trade_status/total_amount/app_id，金额用 BigDecimal。

### 6.5 fulfillment —— FulfillmentOrder 状态机

```
WAIT_SHIP → SHIPPED → ARRIVED → RECEIVED
WAIT_SHIP → CANCELED
```

- 语义：SHIPPED=运输中、ARRIVED=已到货（新增中间态）、RECEIVED=已收货。
- 履约负责发货、送达和用户确认收货，Order 消费履约事件并更新订单状态。发货前取消的命令与结果由 Refund 编排。

### 6.6 refund —— RefundOrder 状态机

```
发货前退款：WAIT_CANCEL_FULFILLMENT → REFUNDING 或 CANCEL_REJECTED
退货退款：APPLIED → APPROVED → RETURN_SHIPPED → REFUNDING；APPLIED → REJECTED
退款结果：REFUNDING → SUCCESS 或 FAILED；FAILED 可人工重试回 REFUNDING
```

- 发货前由 Fulfillment 裁决能否停发。送达后的售后由管理员审批，收到退货并验货后启动退款。

### 6.7 goods —— Spu / Activity

- **Spu**：`0草稿 → 1上架 → 2下架`；`isSearchable()` = status==1。
- **Activity**：`0停用 / 1启用`；`isEffectiveNow()` = 启用且时间窗内。
- 自定义规格模型：SpecKey（规格维度）+ SpecValue（规格值），保留 `sku.specJson` 快照。
- SKU 校验：keyId 属于该 SPU、valueId 属于 keyId、覆盖全部 SpecKey、组合不重复、图片兜底。

### 6.8 auth / user / search

- **auth**：AuthSession（无显式状态，TTL 控制过期：SESSION 30min / RefreshToken 7d）；`AuthDomainService` 编排 SmsVerifyProvider + UserProfileProvider + AuthSessionRepository。
- **user**：纯实体模型，无聚合根、无状态机。
- **search**：SpuIndexDoc 薄模型；`SearchDomainService` 消费商品变更 → GoodsProvider 拉详情 → 计算索引字段 → 写/删 ES。

---

## 7. MQ / RPC 通信契约

### 7.1 契约语义

- **Event**：已发生的业务事实，由**事实发生方**定义（`XxxEvent`，过去式/完成态命名）。
- **Command**：要求目标服务执行动作，由**命令处理方/能力提供方**定义（`XxxCommand`）。
- **DTO**：仅用于 RPC/HTTP 查询入参出参，不作为 MQ 消息命名。
- 幂等键体系：下单/库存锁定/拼团占位=`requestId`；支付流水=`paymentNo`；库存确认/释放=`orderId+动作`；退款=`refundId/refundNo`；MQ 消费=`messageId+consumerGroup`。

### 7.2 MQ Topic 汇总表

| Topic | 生产者 | 消费者 |
|-------|--------|--------|
| `payment.event.topic` | payment（PaymentSuccessEvent） | order（PaymentSuccessConsumer）、refund（PaymentRefundedConsumer） |
| `groupbuy.event.topic` | groupbuy（TeamCreated/Joined/Succeeded/Closed） | groupbuy（stats/zset 投影）、order（GroupTeamSuccess/TeamTimeout） |
| `groupbuy.member.paid` | order | groupbuy（GroupMemberPaidConsumer） |
| `inventory.confirm` | order | inventory（ConfirmInventoryConsumer） |
| `inventory.release` | order | inventory（ReleaseInventoryConsumer） |
| `inventory.refund` | order | inventory（RefundInventoryConsumer） |
| `fulfillment.command.topic` | order | fulfillment（CreateFulfillment/ReceiveFulfillmentConsumer） |
| `fulfillment.event.topic` | fulfillment（Shipped/ArrivedEvent） | order（markShipped/markArrived） |
| `refund.event.topic` | refund（Applied/Approved/Rejected/SucceededEvent） | order（4 个 refund consumer） |
| `payment.command.topic` | refund（RefundPaymentCommand） | payment（RefundPaymentConsumer） |
| `goods.event.topic` | goods（ProductChangedEvent） | search（ProductChangedConsumer） |
| `order.delay.cancel` | order（下单后延时 15min 关单） | order（OrderDelayCancelConsumer） |

### 7.3 Dubbo RPC 服务清单

| 接口 | 实现 | 方法（摘要） |
|------|------|-------------|
| IUserService | UserServiceRpc | getProfile/updateProfile/地址 CRUD/queryUserById/queryUserByPhone/createUserByPhone/batchQueryUsers |
| IAuthService | AuthServiceRpc | sendVerifyCode/login/refresh/logout |
| IGoodsService | GoodsServiceRpc | queryProductDetail + SPU/SKU/Activity/ActivityItem 全套 CRUD |
| IGroupBuyService | GroupBuyServiceRpc | serveForShopDetail/tryReserveGroupSeat/queryGroupOrderReservation |
| IInventoryService | InventoryServiceRpc | lockInventory/markDeductionSuccess/queryStock |
| IOrderService | OrderServiceRpc | createOrder/queryOrder/cancelOrder |
| IPaymentService | PaymentServiceRpc | createPayment/refundPayment/queryPayment/handleAlipayNotify |
| IFulfillmentService | FulfillmentServiceRpc | shipFulfillment/arriveFulfillment/queryFulfillment |
| IRefundService | RefundServiceRpc | applyForRefundOrder/approveRefund/rejectRefund/shipRefundGoods/executeRefund/queryRefund |
| ISearchService | SearchServiceRpc | searchProducts |

**关键规范**：所有 RPC 方法**直接返回 DTO，不返回 `Response<T>` / `Result<T>`**；失败统一抛公共 `com.github.chenzm77.common.exception.AppException(code, info, category)`，公开 RPC 接口显式声明 `throws AppException`；各服务保留自己的 ResponseCode，不再定义私有异常或异常子类。用户信息（userId 等）由网关解析后经 **RpcContext attachment** 透传（key：`x-gbm-user-id` 等），RPC 方法从 `RpcUserContext` 获取，DTO 中不放 userId。

### 7.4 跨服务完整链路

**链路 1 普通订单**：createOrder(RPC) → 发 `order.delay.cancel`(15min) → payment 回调发 `payment.event.topic` → order 发 `inventory.confirm` + `fulfillment.command.topic`，转 WAIT_SHIP → fulfillment 发货/到货发 `fulfillment.event.topic` → order markShipped/markArrived。

**链路 2 拼团订单**：createOrder 前 RPC `occupyTeamSeat`（开团/参团），下单后 `bindOrder` → 支付成功 order 发 `groupbuy.member.paid` → groupbuy 成团判断发 `groupbuy.event.topic`(TeamSucceededEvent) → order `handleGroupSuccessForOrder` 发 `inventory.confirm` + `fulfillment.command.topic`。

**链路 3 退款与资源归还**

| 场景 | 关单和资源 | 资金退款 |
|---|---|---|
| 未付款关单 | Order 取消订单并通过 Outbox 释放库存、团位和预留券 | 无 |
| 已付款拼团失败 | Order 关闭订单，同时安排库存和优惠券归还 | Order 直接向 Payment 发 `RefundPayment` |
| 关单后才发现付款，或付款超期 | 保留已取消状态，沿用关单事务安排的资源释放 | Order 直接向 Payment 发 `RefundPayment` |
| 发货前用户退款 | Refund 请求 Fulfillment 停发，收到取消成功后发布售后进度，Order 关单并归还资源 | Refund 向 Payment 发 `RefundPayment` |
| 送达后用户退货退款 | Refund 验收后发布售后进度，Order 按 `restock` 处理库存并归还优惠券 | Refund 向 Payment 发 `RefundPayment` |

Payment 在结果事件中携带 `refundSource`。系统退款由 Order 更新订单上的 `systemRefundStatus`，用户售后由 Refund 更新退款单并发布进度给 Order。涉及团成员的真实退款状态在资金退款成功后更新。退款失败保留关单和已归还资源，人工重试沿用同一流水号并递增执行版本。

系统退款可在用户订单详情查看。管理员可通过 `GET /api/admin/orders/system-refunds/failed` 翻页查询明确失败的订单（`afterOrderId`、`limit`），用 `POST /api/admin/orders/system-refunds/retry` 提交 `orderId` 和 `expectedVersion` 重试。支付渠道结果未知时，由 Payment 继续核对。

**链路 4 拼团投影**：TeamCreated/Joined/Succeeded/Closed → stats 表 + Redis ZSet 更新。

**链路 5 商品→搜索**：goods 11 种变更（SPU/SKU/ACTIVITY/ACTIVITY_ITEM 的增改删）发 `goods.event.topic`(ProductChangedEvent, changeType) → search 消费，SPU_DELETED 删索引，否则调 goods 查详情重建。

---

## 8. 关键架构决策与规范

1. **RPC vs MQ 选择**：查询/需立即知道结果 → RPC（Dubbo）；状态通知 → MQ；超时任务 → 延时 MQ；读模型投影 → 领域事件。
2. **分布式一致性**：关键推进统一用 **CAS 状态机**（谁 CAS 成功谁继续）；每服务必须幂等；不采用 Seata，下单主链路手写 Saga（业务接口 + 延时消息 + 幽灵扫描补偿）。
3. **跨服务可靠通信**：意向采用 RocketMQ 事务消息（半消息→本地事务→回查）；不采用 Outbox 作主方案。
4. **异常机制**：所有服务依赖普通 JAR `group-buy-market-common`，共用 AppException 与 ErrorCategory；中间服务默认原样传播异常，不做 ACL 异常翻译。Provider SPI Filter 在响应完成后保留 AppException，将未知故障记录日志后归一化；HTTP 状态由网关按 category 决定，不从业务 code 推测。所有服务在 Dubbo 初始化前关闭 `dubbo.compact.enable`，避免旧版泛化异常包装丢失字段；未来网关也遵守此项。Order TCC 依照当前步骤和明确错误码做取消决策，不依赖异常子类；通信超时和未知结果保留恢复路径。完整说明见 `group-buy-market-common/README.md`。
5. **库存一致性**：恒等式 `total = available + locked + sold`；`LOCK_PROCESSING` 超 5 分钟视为幽灵扣减由定时任务补偿。
6. **拼团退款规则**：团成功后成员退款不影响其他成员、不回滚 SUCCESS，通过 `refund_count+1`、`has_refund_after_success=true` 记录派生状态；**禁止 `(activity_id, user_id)` 唯一键**（同一活动可多次参加）。
7. **拼团 Top N**：Redis ZSet 只按"还差支付人数"排序，不引入剩余时间因子；统计允许最终一致。
8. **支付**：`out_trade_no`=支付流水号；支付成功事实以异步 notify 为准；`handleAlipayNotify` 返回纯文本 `success`。
9. **履约**：发货/到货必须发事件通知订单推进（否则订单卡死）；一个订单一个履约单。

---

## 9. 已知问题与待决项（扫描代码发现，需后续处理）

> 这些是当前代码中**实际存在**的缺口/不一致，做需求前先看这里。

1. **groupbuy 成员取消/退款消息断链**：order 发到 `groupbuy.member.cancel` / `groupbuy.member.refund`，但 groupbuy 的 `CancelGroupMemberConsumer`/`RefundGroupMemberConsumer` 监听旧 topic `groupbuy.command.topic` → 消息到不了 groupbuy。
2. **关团超时无触发源**：`GroupTeamTimeoutConsumer` 存在但无生产者、无定时任务发布 `CloseTimeoutTeamCommandDTO`。
3. **成团/超时消费类型不匹配**：order 的 `GroupTeamSuccessConsumer`/`TeamTimeoutConsumer` 用 `OrderCancelledEvent`(期望 orderId) 反序列化 `groupbuy.event.topic`，但 groupbuy 在该 topic 发的 `TeamSucceededEvent`/`TeamClosedEvent` 不含 orderId（TeamClosedEvent 含 cancelOrderIds/refundOrderIds 列表）。
4. **履约创建消息类型不一致**：order 发 `OrderCancelledEvent` 到 `fulfillment.command.topic`，fulfillment 期望 `CreateFulfillmentCommand`，仅靠共有 orderId 松散工作。
5. **PaymentRefundedEvent 未发布**：refund 的 `PaymentRefundedConsumer` 依赖它收尾，但 payment `refundPayment` 当前不发布任何事件 → 退款 REFUNDING→SUCCESS 收尾断链。
6. **ReceiveFulfillmentCommand 无生产者**：`ReceiveFulfillmentConsumer` 存在，但 order `markReceived` 未发布该命令，确认收货依赖 RPC 旧路径。
7. **MQ 契约规范冲突（文档层面）**：`文档合集/MQ消息契约统一修改准则.md`（强契约：契约统一定义在 api.event/api.command，消费者依赖生产者 api 包）与 `v2.1意见.md`（弱契约：收发双方各自定义消息类、字段名一致即可，消费者消息放 trigger/mq/dto）**相互矛盾**，需择一统一。当前代码实践接近弱契约（如 search 的 `ProductChangedEventMessage` 自定义于 trigger 侧）。
8. **goods 事件发布位置**：`ProductChangedEvent` 定义在 goods-api/api.event，但 goods 的 `DomainEventPublisher.publish(topic, event)` 模式与部分服务不一致，个别服务仍在 domain.event 或自定义 Message。

---

## 10. 参考文档索引

### 架构规范（文档合集/ 与根目录）
| 文档 | 价值 |
|------|------|
| `文档合集/DDD分层规范诊断书-domain与application职责边界.md` | **最高价值**：分层职责、domain service 边界、ACL 用法 |
| `文档合集/DDD实践中资源实体与状态机实体的建模区别.md` | 资源型 vs 状态机型实体建模选型 |
| `文档合集/DDD限界上下文概念澄清与项目映射.md` | 服务划分依据（9 上下文） |
| `文档合集/MQ消息契约统一修改准则.md` | 强契约方案（与 v2.1意见 冲突） |
| `文档合集/核心链路.md` | 核心业务链路 + 关键消息清单 |
| `文档合集/项目定位文档-自营拼团电商.md` | 项目定位与业务约束 |
| `文档合集/项目架构评估-DDD与微服务服务划分.md` | 服务划分评估 |
| `v2.1意见.md` | 作者最新思路（弱契约），与准则冲突 |

### 各服务 v2.0 coding 文档（已落地为代码，作为设计依据）
| 服务 | 文档 |
|------|------|
| goods | `group-buy-market-goods/Goods-Service-v2.0最终修改方案.md`、`Goods-Search-Service-Split-Coding文档.md` |
| groupbuy | `group-buy-market-groupbuy/GroupBuy-Service-v2.0修改意见.md` |
| inventory | `group-buy-market-inventory/Inventory-Service-v2.0订单库存状态表改造Coding文档.md`、`OrderInventory充血聚合根重构Coding文档.md` |
| order | `group-buy-market-order/Order-Service-v2.0消息Topic与DomainService调整Coding文档.md` |
| payment | `group-buy-market-payment/Payment-Service-v2.0-Coding文档.md` |
| fulfillment | `group-buy-market-fulfillment/Fulfillment-v2.0-and-Order-Increment-Coding文档.md` |
| refund | `group-buy-market-refund/Refund-v2.0-and-Order-Payment-Adapter-Coding文档.md` |

> 各服务的"审查意见 / AI评审意见" md 多为历史评审过程记录，价值已被吸收进 coding 文档和当前代码，如无具体疑问无需重读。
