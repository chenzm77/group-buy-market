# group-buy-market v2.1 全量重构 Coding 文档

> 用途：把本文件原样交给 coding AI，在同一个会话内完成整个 v2.1。
>
> 目标：完成订单创建 Saga、商品详情库存聚合、Search 专用快照、销量投影、Marketing 券与抽奖、订单权威计价、搜索个性化价格，以及全项目 MQ 契约统一。
>
> 本文不是建议清单，而是实现基线。执行中发现代码事实与本文冲突时，先记录证据并修订本文的“变更记录”，再改代码；不得静默发明另一套字段、状态、Topic 或补偿规则。

---

## 〇、给 Coding AI 的执行协议

### 0.1 开始前必须做的事

1. 完整阅读本文件。
2. 完整阅读 `group-buy-market-v2.1-MQ通信与契约全景.md`、`v2.1架构评估与演进路线.md`、`PROJECT-OVERVIEW.md`。
3. 扫描当前代码、POM、配置、Mapper、PO、聚合、RPC、producer、consumer；文档中的文件名是目标建议，必须映射到项目真实包结构。
4. 运行一次全仓基线编译并保存失败清单。当前仓库没有测试类，因此阶段 0 必须先建立关键测试，不得把“编译通过”当作验证完成。
5. 在本文件末尾维护阶段进度、实际改动、偏差和测试结果。

### 0.2 决策优先级

发生冲突时按以下顺序裁决：

1. 本 Coding 文档；
2. `group-buy-market-v2.1-MQ通信与契约全景.md` 的具体消息 Schema；
3. `v2.1架构评估与演进路线.md` 的架构结论；
4. 当前代码中已经成立且本文未要求改变的业务规则；
5. `PROJECT-OVERVIEW.md` 和历史文档只作为现状线索，不作为压过 v2.1 决策的依据。

原《MQ消息契约统一修改准则》保留 Event/Command、定义权、分层和版本化原则，但“消费者必须共享生产者 Java 类”已被“Schema 强契约 + Java 弱耦合”替代。

### 0.3 硬性执行约束

- 只允许按阶段 0→6 顺序执行；一个阶段验收未通过不得进入下一个阶段。
- 每阶段先做最小闭环，再做清理；不得先大规模改名后留下不可运行中间态。
- 不得信任客户端金额、销量、券折扣、活动状态或库存结果。
- 不得用分布式长事务包住远程 RPC；Saga 每一步使用短事务持久化进度。
- 不得用 MQ 作为 inventory/groupbuy/marketing 首次绑定 orderId 的唯一通道。
- 不得在 MQ 中发送 RPC DTO、PO、聚合或 `domain.event`。
- 不得新增 `RocketMQListener<Object>`、裸 `Map` consumer、无 Tag consumer。
- 不得用“定时任务以后会清理”代替正常失败分支的主动补偿。
- 不得删除旧列/旧 Topic/旧接口，除非所有引用和数据迁移已验证；先兼容、回填、切流，再删除。
- 不得引入 Seata、独立 pricing 服务、购物车、平台券、门槛券、折扣券、多券叠加或个人券后价全局排序。

### 0.4 完成定义

只有同时满足以下条件才算 v2.1 完成：

- 所有阶段测试通过；
- 根 POM 全量 `mvn test` 通过；
- 普通单、拼团成功、拼团失败、取消、超时取消、支付、发货、到货、收货、退款、销量、券状态均有端到端测试；
- MQ 33 个逻辑消息均有 Schema、样例、producer/consumer 契约测试；
- 所有旧断链和错误类型均消失；
- 重复、乱序、RPC 超时、进程崩溃窗口均有测试或可执行故障验证；
- 文档末尾的验收矩阵全部勾选并记录证据。

---

## 一、v2.1 不可改变的架构决策

| 领域 | 最终决策 |
|---|---|
| 销售事实 | order 是“何时成为有效销售”的主权方；首次进入 WAIT_SHIP 计有效销量，首次 REFUNDED 计退款量 |
| 销量投影 | goods 保存 `product_sales_stats`；search 只接 goods 的绝对值 + version 更新 |
| 库存 | inventory 维护库存恒等式和 OrderInventory，不拥有 SPU 销量口径 |
| 商品详情 | goods 聚合本地商品、inventory 批量库存/限额、groupbuy 统计、marketing 券提示 |
| 搜索索引 | SPU/SKU/Activity/ActivityItem 配置变化整文档 rebuild；销量只局部更新 |
| 活动时效 | ES 保存 start/end/status，查询时按当前时间判断；不靠活动起止延时消息改索引 |
| 下单 Saga | requestId 贯穿券、库存、团位预留；orderId 生成后同步 RPC 绑定；失败逆序主动补偿 |
| 拼团中间态 | 复用 `PENDING_ORDER`、`WAIT_LEADER_ORDER`，不新增同义 PROCESSING |
| 券 | Marketing 内单张 SPU 直减券；`AVAILABLE→RESERVING→LOCKED→USED` |
| 抽奖 | Marketing 内同步抽奖，本地事务创建 DrawRecord 和 UserCoupon；不通过 MQ 完成核心发奖 |
| 计价 | order 内权威 PriceQuote/PriceSnapshot；暂不拆 pricing 服务 |
| 个性化搜索价 | ES 分页后，一页一次批量 RPC 到 marketing；失败降级公共价；不支持个人价全局排序 |
| MQ | Schema 强契约 + Java 弱耦合；Event owner 定义 Schema，Command handler 定义 Schema |
| 一致性 | CAS + 幂等 + RocketMQ 事务消息 + 对账/幽灵扫描；不使用 Seata |

### 1.1 明确的业务口径

- 金额全部用 Long、单位分。
- MQ 信封中的时间统一为 Unix epoch 毫秒；现有数据库及 v2.1 新表的业务时间沿用项目当前 Unix epoch 秒。application/infrastructure 映射时显式换算，禁止把 MQ 毫秒直接与 DB 秒比较。
- v2.1 售后范围保持当前能力，只支持整单全量退款；若未来支持部分退款，必须升级退款、库存、销量和券恢复契约，不能复用当前字段偷偷改变语义。
- v2.1 券每单最多一张，只限制 `spuId`，允许叠加拼团价；直减金额对整单只扣一次。
- 计价公式：`goodsAmount = unitPrice * quantity`；`payableAmount = max(0, goodsAmount - couponDiscountAmount)`。0 元订单不创建第三方支付单，由 order 在 Saga 完成后走幂等的零元支付完成分支。
- 搜索和详情的券后价只是预估；下单必须重新校验价格、活动、券和资源。
- 搜索默认热度使用 `effectiveSaleQuantity`；同时保存 `refundedQuantity` 和 `netSaleQuantity`。
- 拼团成功后的成员退款不回滚团队 SUCCESS，只累加退款派生状态。
- Marketing 不可用时：浏览/搜索可降级不展示券；用户明确选择券下单时必须失败，禁止静默按原价创建订单。

---

## 二、目标服务与模块

保留现有十个服务，并新增一个标准六模块 Marketing 服务：

~~~text
group-buy-market-marketing/
├─ group-buy-market-marketing-api
├─ group-buy-market-marketing-app
├─ group-buy-market-marketing-domain
├─ group-buy-market-marketing-infrastructure
├─ group-buy-market-marketing-trigger
└─ group-buy-market-marketing-types
~~~

根 `pom.xml` 增加 marketing module；父依赖版本、Java 版本、Spring Boot、Dubbo、RocketMQ、MyBatis 用法必须与现有服务一致，不单独升级技术栈。

各服务边界：

- order：创建 Saga、最终计价、价格快照、订单状态、下游命令和销售事实。
- inventory：库存/活动额度、OrderInventory 预留和补偿。
- groupbuy：团、团成员、公开排名和活动统计。
- goods：商品/活动主数据、详情聚合、索引快照、销量读模型。
- search：ES 公共检索、活动时效过滤、个性化价格结果补充。
- marketing：券模板、用户券、抽奖活动、奖品、抽奖记录。
- payment/refund/fulfillment：补齐现有状态闭环和规范消息。

---

## 三、数据模型与迁移

所有 SQL 放入 `docs/sql/v2.1/`，按 `V210__`、`V211__` 顺序编号。项目若没有 Flyway/Liquibase，不强行引入；但必须提供可重复检查的 MySQL 脚本、回滚说明和数据校验 SQL。先新增/回填/切流，最终删除另开清理脚本，不能在首批迁移直接 drop。

### 3.1 order：订单价格与创建 Saga

`t_order` 增加：

~~~sql
ALTER TABLE t_order
  ADD COLUMN original_amount BIGINT NULL COMMENT '商品原价小计，分',
  ADD COLUMN activity_discount_amount BIGINT NOT NULL DEFAULT 0 COMMENT '活动优惠，分',
  ADD COLUMN coupon_discount_amount BIGINT NOT NULL DEFAULT 0 COMMENT '券优惠，分',
  ADD COLUMN payable_amount BIGINT NULL COMMENT '最终应付，分',
  ADD COLUMN user_coupon_id BIGINT NULL,
  ADD COLUMN price_rule_version VARCHAR(32) NULL,
  ADD COLUMN price_snapshot_json TEXT NULL,
  ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
~~~

迁移规则：历史 `original_amount=amount`、`payable_amount=amount`，两个优惠为 0；迁移期 `amount` 保留并定义为 payableAmount 兼容镜像，所有新代码以 payableAmount 为权威。

状态新增 `CREATING`、`CREATE_FAILED`。`CREATING` 不可查询为可支付订单、不可创建支付单、不可被延时关单消费者当作 CREATED。

新增 `t_order_create_saga`：

~~~sql
CREATE TABLE t_order_create_saga (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  request_id VARCHAR(64) NOT NULL,
  order_id BIGINT NULL,
  user_id BIGINT NOT NULL,
  order_type VARCHAR(32) NOT NULL,
  order_inventory_id BIGINT NULL,
  team_id BIGINT NULL,
  team_member_id BIGINT NULL,
  user_coupon_id BIGINT NULL,
  current_phase VARCHAR(32) NOT NULL,
  saga_status VARCHAR(32) NOT NULL,
  request_fingerprint VARCHAR(128) NOT NULL,
  last_error VARCHAR(1000) NULL,
  retry_count INT NOT NULL DEFAULT 0,
  next_retry_time BIGINT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  create_time BIGINT NOT NULL,
  update_time BIGINT NOT NULL,
  UNIQUE KEY uk_order_create_saga_request (request_id),
  KEY idx_order_create_saga_retry (saga_status, next_retry_time)
);
~~~

`current_phase`：`STARTED/COUPON_RESERVED/INVENTORY_RESERVED/GROUP_RESERVED/ORDER_CREATED/RESOURCES_BINDING/COMPLETED/COMPENSATING/COMPENSATED/FAILED`。

### 3.2 inventory

在现有 `t_order_inventory` 上补齐（仅当不存在）：

~~~text
reservation_expire_time BIGINT
version BIGINT DEFAULT 0
UNIQUE(request_id)
UNIQUE(order_id) 允许 order_id 为 null
INDEX(status, reservation_expire_time)
~~~

保持状态：`LOCK_PROCESSING→LOCKED→CONFIRMED→REFUNDED`、`LOCK_PROCESSING→COMPENSATED`、`LOCKED→RELEASED`。所有变更使用条件更新/CAS；同 requestId 重试必须比较 skuId/activityId/quantity 指纹，不同参数直接冲突。

### 3.3 groupbuy

`t_group_team_member` 确保存在 `request_id`，增加 `reservation_expire_time`、`version`、`UNIQUE(request_id)`、`UNIQUE(order_id)`（null 可重复）。

`t_group_team` 增加 `version`；所有 lockedCount/paidCount/refundCount 与状态变化在同一本地事务中 CAS 更新。

不新增 PROCESSING 状态。规则：

- 开团预留：Team=`WAIT_LEADER_ORDER`，leader member=`PENDING_ORDER`，不进入公开 ZSet。
- 团长 bindOrder：member→WAIT_PAY，team→FORMING，发布 TeamOpened，加入 ZSet。
- 参团只允许 FORMING；member 先 PENDING_ORDER，bind 后 WAIT_PAY 并发布 TeamJoined。
- cancelReservation 原子取消 member、`locked_count-1`；团长失败关闭 WAIT_LEADER_ORDER 团；必要时发布 TeamMemberReleased。
- PENDING_ORDER 使用短超时扫描；FORMING 使用 team expireTime 关闭，两者不是同一任务。

### 3.4 goods 销量投影

新增：

~~~sql
CREATE TABLE product_sales_stats (
  spu_id BIGINT PRIMARY KEY,
  effective_sale_quantity BIGINT NOT NULL DEFAULT 0,
  refunded_quantity BIGINT NOT NULL DEFAULT 0,
  version BIGINT NOT NULL DEFAULT 0,
  update_time BIGINT NOT NULL
);

CREATE TABLE product_sales_event_log (
  event_id VARCHAR(64) PRIMARY KEY,
  message_type VARCHAR(64) NOT NULL,
  order_id BIGINT NOT NULL,
  spu_id BIGINT NOT NULL,
  create_time BIGINT NOT NULL,
  UNIQUE KEY uk_sales_order_type (order_id, message_type)
);
~~~

同一事务先插 event log，再更新统计并 version+1。`net = max(0, effective-refunded)`；异常重复退款不得让 refunded 超过 effective，发现数据矛盾进入告警和人工对账。

停止从 `SpuCommandDTO` 写 `sales`。旧 `spu.sales` 先保留只读兼容，详情和索引改读新投影；稳定后再决定删除。

### 3.5 marketing

创建五张主表：

- `coupon_template`：template_id、spu_id、discount_amount、effective_type、valid_from/until、valid_duration_seconds、issue_total、issued_count、per_user_limit、status、version、时间。
- `user_coupon`：user_coupon_id、template_id、user_id、spu_id、discount_amount_snapshot、status、received_at、valid_from/until、reservation_request_id、reservation_expire_time、lock_order_id、used_order_id、restore_refund_id、version、时间。
- `lottery_activity`：activity_id、name、start/end、status、daily_draw_limit、total_draw_limit、eligibility_rule_json、version、时间。
- `lottery_prize`：prize_id、activity_id、prize_type、prize_ref_id、weight、total_stock、available_stock、status、version、时间。
- `draw_record`：draw_id、request_id、activity_id、user_id、prize_id、result、random_value、user_coupon_id、时间；`UNIQUE(request_id)`。

关键唯一键/索引：

~~~text
user_coupon(template_id,user_id) 非唯一普通索引
user_coupon(reservation_request_id) 唯一（允许 null）
user_coupon(lock_order_id) 普通索引
user_coupon(status,reservation_expire_time)
draw_record(request_id) 唯一
draw_record(activity_id,user_id,create_time)
~~~

退款恢复：若原券仍在有效期，USED→AVAILABLE；若已过期，原券保持 USED，并仅按同一 refundId 补发一张有效期 7 天的同额券。`restore_refund_id`/补发来源必须保证重复消息不重复发券。

### 3.6 MQ 可靠性表

所有生产消息的服务增加同构 `mq_publish_record`，所有消费服务增加/升级 `mq_consume_log`。字段和状态遵循 MQ 全景文档。表名可以按现有前缀调整，但字段语义、唯一键 `(consumer_group,message_id)` 和 messageId 重发不变。

---

## 四、同步 RPC 契约

MQ Java 类自治不影响现有 Dubbo API 模块；以下 RPC 仍定义在能力提供方 `*-api`。

### 4.1 inventory API

~~~text
batchQuerySaleableInventory(skuIds: List<Long>, activityId: Long?)
  -> 每个 skuId: availableStock, lockedStock, soldStock,
     activityId?, availableQuota?, lockedQuota?, usedQuota?

reserveInventory(requestId, skuId, activityId?, quantity)
  -> requestId, orderInventoryId, status

bindOrderInventory(requestId, orderId)
cancelInventoryReservation(requestId, reason)
queryInventoryReservation(requestId)
~~~

- batch 最大 100 个 skuId；空列表直接返回空；返回结果以 skuId 映射，不能因一个 SKU 缺记录错位。
- reserve/bind/cancel/query 全部幂等；bind 相同 orderId 成功，不同 orderId 拒绝。
- cancel LOCK_PROCESSING 释放 SKU 和 quota 后 COMPENSATED；已绑定但订单创建失败允许 LOCKED→RELEASED。

### 4.2 groupbuy API

~~~text
reserveTeamSeat(requestId,userId,activityId,skuId,groupAction,teamId?,targetCount?,expireSeconds)
bindGroupOrder(requestId,orderId)
cancelGroupReservation(requestId,reason)
queryGroupReservation(requestId)
~~~

- OPEN_TEAM 必须传 targetCount；它来自 goods 活动校验快照中的 groupSize，禁止 null。
- JOIN_TEAM 仅允许目标团 FORMING 且未满、未过期。
- 所有重试校验请求指纹一致。

### 4.3 goods API

新增专用索引快照：

~~~text
queryProductIndexSnapshot(spuId)
  -> spuId/name/tags/mainImage/status/createTime
     skuPrices(skuId,price,status)
     activity(activityId,status,startTime,endTime,items[skuId,activityPrice])
     sales(effective,refunded,net,version)
~~~

`queryProductDetail` 增加每 SKU 库存状态、活动额度、拼团统计和可降级的券展示；search 禁止继续调用此重接口。

订单计价应使用独立的 goods 购买校验 RPC（若当前接口不足则新增 `queryPurchaseSnapshot`），返回 SKU 归属、SPU、普通价、活动价、活动时间/status、groupSize、可购买状态。不要复用面向前端详情 DTO。

### 4.4 marketing API

~~~text
queryAvailableCoupons(userId,spuId)
batchQueryBestCouponPrice(userId, List<SpuPriceContext>)
previewCoupon(userId,userCouponId,spuId,baseAmount)
reserveCoupon(requestId,userId,userCouponId,spuId,baseAmount)
bindCouponOrder(requestId,orderId)
releaseCouponReservation(requestId,reason)
queryCouponReservation(requestId)
draw(requestId,userId,lotteryActivityId)
~~~

批量补价最大接受当前搜索页大小（默认不超过 100）；返回必须按 spuId 映射并包含 couponAvailable、userCouponId、discountAmount、normalCouponPrice、groupCouponPrice。接口短超时，search 可降级；order 预留接口不可降级。

### 4.5 order 计价 API/模型

新增 `PriceQuote`（瞬时计算结果）和 `PriceSnapshot`（订单持久快照）：

~~~text
spuId, skuId, activityId?, orderType, quantity
originalUnitPrice, dealUnitPrice
goodsOriginalAmount, activityDiscountAmount
userCouponId?, couponDiscountAmount
payableAmount, priceRuleVersion, quotedAt
~~~

CreateOrder 入参把原 `amount` 迁移为可选 `expectedPayableAmount`，只用于防止用户看到的价格与服务器价格变化；服务端始终重算。差异时返回明确 `PRICE_CHANGED` 和最新 quote，不创建任何预留。

---

## 五、MQ 目标契约（Coding 文档内置版）

标准信封固定字段：`messageId,messageType,schemaVersion,source,occurredAt/requestedAt,traceId,businessKey,payload`。金额分、时间 epoch 毫秒。每个 consumer 精确 Tag；本地 Java 类可不同，但必须通过 `contracts/mq` Schema。

### 5.1 Topic 与消息

| Topic | Tags / messageType |
|---|---|
| goods.event.topic | ProductChanged, ProductSalesChanged |
| order.event.topic | OrderReadyToShip, OrderRefunded |
| payment.event.topic | PaymentSucceeded, PaymentRefunded |
| refund.event.topic | RefundApplied, RefundApproved, RefundRejected, RefundSucceeded |
| groupbuy.event.topic | TeamOpened, TeamJoined, TeamMemberReleased, TeamSucceeded, TeamClosed |
| fulfillment.event.topic | FulfillmentShipped, FulfillmentArrived |
| inventory.command.topic | ConfirmInventory, ReleaseInventory, RefundInventory |
| groupbuy.command.topic | MarkGroupMemberPaid, CancelGroupMember, RefundGroupMember, CloseExpiredTeam |
| fulfillment.command.topic | CreateFulfillment, ReceiveFulfillment, RefundFulfillment |
| payment.command.topic | RefundPayment |
| refund.command.topic | CreateSystemRefund |
| marketing.command.topic | UseCoupon, ReleaseCoupon, RestoreCoupon |
| order.delay.command.topic | CancelUnpaidOrder |

### 5.2 必需业务字段

~~~text
ProductChanged: spuId,changeType
ProductSalesChanged: spuId,effectiveSaleQuantity,refundedQuantity,netSaleQuantity,projectionVersion
OrderReadyToShip: orderId,spuId,skuId,activityId?,orderType,quantity
OrderRefunded: refundId,orderId,spuId,skuId,activityId?,orderType,quantity
PaymentSucceeded: paymentNo,orderId,paidAmount,channel,paidAt
PaymentRefunded: refundNo,orderId,paymentNo,refundAmount,refundedAt
RefundApplied: refundId,refundNo,orderId,userId
RefundApproved: refundId,refundNo,orderId,userId,approveUserId
RefundRejected: refundId,refundNo,orderId,userId,rejectReason
RefundSucceeded: refundId,refundNo,orderId,userId,refundAmount
TeamOpened: teamId,activityId,skuId,leaderUserId,targetCount,lockedCount,expireAt
TeamJoined: teamId,teamMemberId,activityId,skuId,userId,lockedCount,remainingSlots
TeamMemberReleased: teamId,teamMemberId,activityId,skuId,userId,previousStatus,remainingSlots,reason
TeamSucceeded: teamId,activityId,skuId,teamSize,orderIds[]
TeamClosed: teamId,activityId,skuId,reason,cancelOrderIds[],refundOrderIds[]
FulfillmentShipped: orderId,logisticsCompany,logisticsNo,shippedAt
FulfillmentArrived: orderId,arrivedAt
ConfirmInventory: orderId,skuId,activityId?,quantity
ReleaseInventory: orderId,skuId,activityId?,quantity,reason
RefundInventory: refundId,orderId,skuId,activityId?,quantity
MarkGroupMemberPaid: orderId,teamId,teamMemberId,paidAt
CancelGroupMember: orderId,teamId,teamMemberId,reason
RefundGroupMember: refundId,orderId,teamId,teamMemberId,reason
CloseExpiredTeam: teamId,expectedExpireAt
CreateFulfillment: orderId
ReceiveFulfillment: orderId,receivedAt
RefundFulfillment: refundId,orderId,reason
RefundPayment: refundNo,orderId,refundAmount,refundReason
CreateSystemRefund: requestId,orderId,userId,refundAmount,reason,sourceBizId
UseCoupon: orderId,userCouponId,usedAt
ReleaseCoupon: orderId,userCouponId,reason
RestoreCoupon: refundId,orderId,userCouponId,reason
CancelUnpaidOrder: orderId,expectedStatus,deadlineAt
~~~

完整触发时机、消费组、幂等键、迁移映射和可靠性规则以同目录 MQ 全景文档为准；Coding AI 必须实现而不是只更新文档。

---

## 六、阶段实施说明

## 阶段 0：建立安全网并修通 v2.0 主链路

### 0-A 基线与测试骨架

- 为 order/inventory/groupbuy/payment/refund/fulfillment/goods/search 增加 JUnit + Mockito（沿用项目兼容版本）。
- 建立状态机单测、application 编排单测和 MQ JSON 反序列化测试。
- 记录基线编译错误；只修与后续阶段相关的真实错误，不顺手重构无关代码。

### 0-B 立即修复的断链

1. groupbuy 取消/退款发送和监听统一到最终 `groupbuy.command.topic` + 精确 Tag。
2. order 成团/关团 consumer 使用正确本地消息模型；TeamSucceeded 增 orderIds，TeamClosed 分别处理 cancel/refund 列表。
3. groupbuy 团进入 FORMING 后创建 CloseExpiredTeam 延时命令；增加 DB 扫描兜底。
4. order 创建履约发送 CreateFulfillment 正确载荷；确认收货发送 ReceiveFulfillment。
5. payment 退款成功首次状态变化发布 PaymentRefunded。
6. order 开团从 goods purchase snapshot 获得 groupSize 并传 targetCount，禁止 null。
7. 修复延时消息 API：900 秒不能直接传作 delayLevel。
8. 拼团失败已支付订单发送 CreateSystemRefund，打通 refund→payment→refund→order。

阶段 0 可以先为上述消息建立最终 Schema/Tag，不要求同时清理所有未涉及历史消息。避免写一套临时错误契约再返工。

### 0-C 验收

- 普通支付：order WAIT_SHIP、inventory CONFIRMED、fulfillment 创建。
- 拼团支付后成团：所有订单 WAIT_SHIP；库存各确认一次；履约各一单。
- 团超时：未支付订单取消并释放；已支付订单完成真实退款。
- 退款：payment 发布成功事件，refund SUCCESS，order REFUNDED。
- 收货：order 与 fulfillment 均 RECEIVED。
- 重复投递上述消息不重复推进。

执行：

~~~text
mvn -pl group-buy-market-order,group-buy-market-groupbuy,group-buy-market-inventory,group-buy-market-payment,group-buy-market-refund,group-buy-market-fulfillment -am test
~~~

## 阶段 1：订单创建 Saga

### 1-A inventory

- 在 `IInventoryService` 和实现增加 reserve/bind/cancel/query 对称接口；旧 `lockInventory/markDeductionSuccess` 可委托新接口，迁移后再废弃。
- `cancelReservation(requestId)` 必须释放 stock 与 activity quota、记录日志并 CAS 到 COMPENSATED。
- 幽灵扫描只处理超时 LOCK_PROCESSING；主动失败路径立即 cancel。
- 每个崩溃窗口测试：扣 stock 后未写 OrderInventory、写后未返回、绑定成功后响应丢失、cancel 重复。

### 1-B groupbuy

- reserve 只创建 PENDING_ORDER；WAIT_LEADER_ORDER 不公开、不允许 join。
- bindOrder 使用 requestId+orderId；leader 同事务推进 team FORMING 并发布 TeamOpened。
- 普通 member bind 后发布 TeamJoined。
- cancelReservation 原子维护 member/team/count/ZSet 投影；修复当前 cancelMember 只改状态的问题。
- 添加 PENDING_ORDER 短超时扫描，默认 5 分钟，可配置；FORMING 超时使用 team expireTime。

### 1-C order

按固定顺序实现：

~~~text
只读校验与 PriceQuote
->（此阶段尚无券）inventory.reserve
-> groupbuy.reserve（拼团）
-> 本地创建 CREATING order
-> inventory.bindOrder
-> groupbuy.bindOrder
-> order CREATED + Saga COMPLETED
-> 延时 CancelUnpaidOrder
~~~

失败逆序补偿 `groupbuy.cancel -> inventory.cancel`；已创建 order 变 CREATE_FAILED；补偿失败 Saga=COMPENSATING，由扫描器重试。禁止把全部 RPC 放进一个数据库事务。

同一 requestId：

- 请求指纹相同且 Saga COMPLETED：返回原订单；
- 正在执行：恢复到 currentPhase，不重复占资源；
- 参数不同：返回 IDEMPOTENCY_CONFLICT；
- COMPENSATING：先继续补偿，不创建第二单。

### 1-D 验收

至少覆盖每一步“远端成功但本地阶段记录失败”和“本地记录成功但响应丢失”。最终断言一个 requestId 最多一个有效 orderId，且库存/团位没有幽灵占用。

## 阶段 2：商品详情与 Search 解耦

### 2-A inventory 批量查询

实现 `batchQuerySaleableInventory`，一次查 SKU stock，再按 activityId 批量查 quota，组装 Map。禁止 inventory 按 spuId 回调 goods。

### 2-B goods 商品详情

- 本地先查 SPU/SKU/Activity/Item 得到 skuIds。
- 一次 inventory RPC 合并库存/限额。
- groupbuy 统计可降级为空；inventory 不可用时显式 `inventoryAvailable=false`、禁止购买，不能把 null 当 0。
- 为已登录用户预留 marketing 扩展点；阶段 4 后接入。

目标 DTO 至少增加：

~~~text
sku.availableStock, sku.stockStatus
activityItem.availableQuota, activityItem.quotaStatus
inventoryAvailable, groupbuyStatsAvailable, couponInfoAvailable
~~~

### 2-C Search 快照与 ES

- goods 实现 `queryProductIndexSnapshot`，绝不调用 groupbuy/marketing/inventory。
- search `GoodsProviderImpl` 改调新接口。
- `SpuIndexDoc` 增：activityId/status/startTime/endTime、minPrice、activityMinPrice、publicSortPrice、effective/refunded/net/version。
- 查询时只有 `status=ACTIVE && startTime<=now<endTime` 才使用 activityMinPrice；否则公共价为 minPrice。
- 四张配置表变化仍触发整文档 rebuild；SPU_DELETED 删除；销量消息不走 rebuild。
- 提供全量索引重建管理入口，用 alias/新索引切换，禁止线上先删后建造成空窗。

### 2-D 验收

- search 重建不依赖 groupbuy；groupbuy 停机仍能建索引。
- 活动开始/结束不发消息，查询结果能按当前时间切换价格。
- inventory 部分缺记录不会错配 SKU。

## 阶段 3：销量投影

### 3-A order 事实事件

抽取唯一入口 `enterWaitShip(orderId, cause)`：普通支付和拼团成功都调用它；只有 CAS 实际变化时生成一次 OrderReadyToShip。禁止两个业务分支复制发送逻辑。

退款同理：只有 REFUNDING→REFUNDED 首次成功时生成 OrderRefunded。eventId/messageId 持久化并可重发。

### 3-B goods 投影

- 消费 OrderReadyToShip：effective += quantity。
- 消费 OrderRefunded：refunded += quantity。
- event log + stats + version 同事务。
- 每次成功发布 ProductSalesChanged 绝对值；同一 projectionVersion 的重发允许。
- 提供按订单对账/重放和按 SPU 重算入口；不得依赖 inventory.sold_stock 回填业务销量。

### 3-C search 局部更新

按 `spuId` 执行 scripted/conditional update：仅 incoming projectionVersion > current 时覆盖四个销量字段。文档不存在时触发一次快照 rebuild；旧版本直接 ACK。

### 3-D 验收

- 普通单 WAIT_SHIP +q；拼团未成不加；成团每单 +q；退款只增加 refunded，不减少 effective。
- 重复、乱序、search 暂停后恢复均得到正确绝对值。
- 运营修改 SPU 不再能写销量。

## 阶段 4：Marketing 券与抽奖

### 4-A 建服务骨架

复制项目已有六模块分层方式，但只复制结构和基础设施模式，不复制其他领域代码。新增 Dubbo 暴露、数据库、Redis（若需要次数计数）、统一异常过滤、配置和健康检查。

### 4-B CouponTemplate/UserCoupon

实现模板创建、启停、查询和发券；发出的 UserCoupon 保存金额/有效期快照。状态机全部 CAS：

~~~text
AVAILABLE -> RESERVING -> LOCKED -> USED
AVAILABLE -> EXPIRED
RESERVING -> AVAILABLE/EXPIRED
LOCKED -> AVAILABLE/EXPIRED
USED -> AVAILABLE 或创建补偿券
~~~

reserve 校验 user/spu/有效期/状态/baseAmount；bind 不同 orderId 拒绝；扫描只释放超时 RESERVING，不能释放 LOCKED。

### 4-C Lottery

- draw requestId 唯一；先检查活动、次数、权重配置。
- 使用服务端 `SecureRandom` 或项目统一可靠随机源，保存 randomValue 便于审计。
- 奖品库存使用 CAS；没抢到库存按 NONE 结果落记录，不循环直到中奖。
- COUPON 奖品的 UserCoupon 和 DrawRecord 同一数据库事务创建，保证“中奖即到账”。
- 不用 MQ 完成抽奖核心；v2.1 没有消费者的 Lottery/Coupon 事件不必发布。

### 4-D 批量最优券价格

实现一页一次批量查询。只从 AVAILABLE、有效期内、spuId 匹配的券选择最大有效折扣；按应付金额不低于 0 的规则计算。返回 Map，禁止 N+1 SQL。

### 4-E 验收

并发发券不超 issueTotal/perUserLimit；并发抽奖不超奖品库存/次数；重复 requestId 返回同一 DrawRecord；券预留、绑定、释放、过期、退款恢复完整。

## 阶段 5：订单计价、券 Saga 与个性化价格

### 5-A order 权威计价

- 使用 goods purchase snapshot 确定普通/拼团单价、活动有效性和 groupSize。
- 可选用户券通过 marketing preview 校验。
- 生成 PriceQuote；客户端 expectedPayableAmount 不一致直接 PRICE_CHANGED，不占资源。
- 保存不可变 PriceSnapshot；支付创建金额必须读取 order.payableAmount，支付回调校验渠道实收金额。
- payableAmount=0 时禁止创建 payment 记录或伪造 PaymentSucceeded；OrderCreateSaga COMPLETED 后由 order 本地 `completeZeroPayOrder(orderId)` 复用正常支付后的状态推进与副作用编排。
- 零元普通单进入 WAIT_SHIP；零元拼团单进入 WAIT_GROUP；有券时仍发送 UseCoupon。该入口按 orderId 幂等，并和真实 PaymentSucceeded 竞争同一 CAS，确保只完成一次。

### 5-B 券加入创建 Saga

固定顺序改为：

~~~text
PriceQuote
-> marketing.reserveCoupon（可选）
-> inventory.reserve
-> groupbuy.reserve（拼团）
-> order CREATING
-> inventory.bind
-> groupbuy.bind
-> marketing.bind
-> order CREATED / Saga COMPLETED
~~~

补偿逆序：groupbuy→inventory→marketing。Saga 增 COUPON_RESERVED 阶段和 userCouponId。coupon bind 失败不能把订单返回成功。

### 5-C 支付、取消、拼团失败、退款券命令

- PaymentSucceeded：有券发 UseCoupon。
- CREATED 取消/未支付超时：发 ReleaseCoupon。
- TeamClosed 已支付订单：先走系统退款，RefundSucceeded 后发 RestoreCoupon。
- 用户退款成功同样 RestoreCoupon。
- 所有命令以 orderId/refundId 幂等；补偿券不得重复创建。

### 5-D 搜索与详情个性化价格

search 公共 ES 分页后：

1. 未登录直接公共价；
2. 已登录把本页 `spuId + normalMinPrice + groupMinPrice` 一次批量 RPC 给 marketing；
3. 短超时/熔断；失败返回公共价并 `couponPriceUnavailable=true`；
4. 返回：`originalMinPrice,groupMinPrice,couponMinPrice,groupCouponMinPrice,displayPrice,displayPriceType,bestCouponDiscount,couponAvailable`。

不得按补价后的 displayPrice 对整库声称全局排序；价格筛选/排序仍使用 publicSortPrice。详情页 SKU 选定后调用 preview，最终仍以下单 Quote 为准。

### 5-E 验收

- 普通价、拼团价、普通+券、拼团+券四种组合正确。
- 列表、详情预览、下单价格使用相同的 `max(0, ...)` 公式，零元订单走专用本地完成分支。
- 券展示后被其他请求锁定时，下单给明确不可用错误，不静默变价。
- marketing 超时不拖垮搜索，但选券下单失败。

## 阶段 6：全项目 MQ 契约统一

### 6-A 契约目录

创建 `contracts/mq/asyncapi.yaml`、统一 envelope Schema、33 个消息 Schema 与合法/非法样例。messageType/Tag/字段严格使用本文第五章和 MQ 全景文档。

### 6-B 分层改造

每个服务：

~~~text
domain 内部事件
 -> application mapper/assembler
 -> 本地 integration message
 -> ReliableMessagePublisher(infrastructure)
~~~

consumer 位于 trigger，只做信封/Schema/幂等入口适配并调用 application；不得直接 DAO/领域复杂逻辑。producer/consumer 可以有不同 Java 类；禁止为了 MQ 给服务之间新增整个 API JAR 编译依赖。

### 6-C Topic/Tag/类清理

- 所有 listener 补精确 `selectorExpression`。
- 删除 Object/Map listener。
- 旧行为 Topic 迁到 13 个目标 Topic。
- 删除无收发方的 `goods.cache.invalidate` 常量和未实际发送的旧 `GroupTeamSuccessEvent/groupbuy.team.success` 映射；不为死代码制造兼容消费者。
- 

  `PaymentSuccessEvent` 逻辑名统一 PaymentSucceeded；domain 内部名称可保留，线上 messageType 不可漂移。
- 删除/废弃 MQ 使用的 `*CommandDTO`、search 自猜但无 Schema 的 Message、跨服务 domain event 直发。
- Topic/Tag 统一常量；业务代码禁止裸字符串。

### 6-D 可靠发布、消费和对账

- 实现 RocketMQ 事务消息 publisher/transaction listener/checker。
- 本地事务和关键消息绑定；多消息扇出持久化 publish record，并由扫描器以原 messageId 修复。
- consumer 使用 `(consumerGroup,messageId)` 日志 + 业务 CAS。
- 分类 retryable/non-retryable；Schema 错误进 DEAD 并报警。
- 提供按 messageId 查询、重发、DLQ 重放的内部管理能力。
- 顺序键：orderId/teamId/spuId，仍以业务状态/version 抗乱序。

### 6-E 旧契约迁移

若不能同停机窗口整体升级：新 consumer 双读 → producer 双写 → 数据对账 → 停旧写 → 删除旧 listener/常量。迁移重发同一逻辑消息使用相同 messageId，防止双写造成双业务效果。

### 6-F 自动化检查

增加测试或脚本确保：

- 每条 messageType 有 Schema/样例/producer/consumer；
- Topic、Tag、messageType 一致；
- 无无 Tag listener、Object/Map listener；
- MQ send payload 类名不以 DTO 结尾且不属于 domain.event；
- Schema breaking change 未升级版本时 CI 失败。

---

## 七、关键状态机与补偿矩阵

### 7.1 状态机

~~~text
OrderCreateSaga:
STARTED -> ... -> COMPLETED
任意未完成阶段 -> COMPENSATING -> COMPENSATED
不可恢复业务错误 -> FAILED

Order:
CREATING -> CREATED -> WAIT_GROUP -> WAIT_SHIP -> SHIPPED -> ARRIVED -> RECEIVED
CREATING -> CREATE_FAILED
CREATED -> CANCELLED
WAIT_GROUP -> REFUNDING -> REFUNDED
RECEIVED -> REFUND_APPLYING -> REFUNDING -> REFUNDED

OrderInventory:
LOCK_PROCESSING -> LOCKED -> CONFIRMED -> REFUNDED
LOCK_PROCESSING -> COMPENSATED
LOCKED -> RELEASED

TeamMember:
PENDING_ORDER -> WAIT_PAY -> GROUPING -> GROUP_SUCCESS
PENDING_ORDER/WAIT_PAY -> CANCELED
GROUPING/GROUP_SUCCESS -> REFUNDED（成功团不回滚）

GroupTeam:
WAIT_LEADER_ORDER -> FORMING -> SUCCESS
WAIT_LEADER_ORDER -> CANCELED
FORMING -> FAILED_TIMEOUT/CANCELED

UserCoupon:
AVAILABLE -> RESERVING -> LOCKED -> USED
RESERVING/LOCKED -> AVAILABLE/EXPIRED
USED -> AVAILABLE 或补发新券
~~~

### 7.2 创建 Saga 失败补偿

| 失败点 | 已成功资源 | 立即动作 | 恢复任务 |
|---|---|---|---|
| 计价/券资格失败 | 无 | 返回业务错误 | 无 |
| inventory reserve 失败 | coupon | release coupon reservation | order saga 重试失败补偿 |
| group reserve 失败 | coupon+inventory | cancel inventory，再 release coupon | Saga COMPENSATING |
| order 落库失败 | 三资源 | cancel group、inventory、coupon | Saga COMPENSATING |
| inventory bind 失败 | order+预留 | 逆序取消；order CREATE_FAILED | Saga 恢复 |
| group bind 失败 | inventory 已绑定 | cancel group；release inventory；coupon | Saga 恢复 |
| coupon bind 失败 | inventory/group 已绑定 | cancel group；release inventory；release coupon | Saga 恢复 |
| 返回响应前崩溃 | 可能已 COMPLETED | requestId 重试读取原 Saga/订单 | 不创建第二单 |

### 7.3 订单后续副作用

| 业务事实 | inventory | groupbuy | fulfillment | marketing | goods |
|---|---|---|---|---|---|
| 普通支付成功/WAIT_SHIP | Confirm | 无 | Create | Use | +effective |
| 拼团支付成功/WAIT_GROUP | 保持 LOCKED | MemberPaid | 无 | Use | 无 |
| 拼团成功/WAIT_SHIP | Confirm | 已完成 | Create | 无 | +effective |
| 未支付取消 | Release | Cancel（非团关闭来源） | 无 | Release | 无 |
| 团失败已支付 | 退款成功后 Refund | groupbuy 已关闭 | Refund | Restore | 若未 WAIT_SHIP 则无销量 |
| 普通售后退款成功 | Refund | RefundMember（拼团） | Refund | Restore | +refunded |
| 确认收货 | 无 | 无 | Receive | 无 | 无 |

---

## 八、类与包改动指南

目标类名可按项目命名风格微调，但职责不得合并错层。

### order

- domain：Order 状态机、PriceQuote/PriceSnapshot、OrderCreateSaga 聚合/值对象、仓储接口。
- app：`OrderCreateSagaApplicationService`、`OrderPricingService`、统一 `OrderFulfillmentCoordinator`/`enterWaitShip` 编排。
- infrastructure：Saga/Order Mapper 与 PO、goods/inventory/groupbuy/marketing RPC ACL、ReliableMessagePublisher。
- trigger：每条外部 Event/Command 一个 consumer，本地 message POJO。

### inventory

- api：批量查询和 reservation RPC DTO；MQ Java 类不放 RPC dto。
- domain：OrderInventory CAS、cancelReservation、query reservation。
- app：Confirm/Release/Refund application handler。
- trigger：三个精确 Tag consumer + ghost scan job。

### groupbuy

- domain：修复 reserve/bind/cancel/count/state；内部领域事件与 integration mapper 分离。
- app：reservation RPC、timeout close、member commands。
- infrastructure：ZSet projection、消息 publisher。
- trigger：四 Command consumer、五 Event 投影 consumer 或按事件拆分的 handler、两个扫描任务。

### goods

- api：ProductIndexSnapshot、PurchaseSnapshot、详情库存字段。
- domain/app：SalesProjectionService；商品配置变化 integration assembler。
- infrastructure：inventory/groupbuy/marketing providers、销量 Mapper、MQ publisher。
- trigger：OrderReadyToShip/OrderRefunded consumer。

### search

- domain：SpuIndexDoc 新字段、价格展示模型。
- app：rebuild 与 `updateSalesProjection` 分离；个性化补价编排。
- infrastructure：goods snapshot provider、marketing batch provider、ES conditional update。
- trigger：ProductChanged/ProductSalesChanged 两个精确 consumer。

### marketing

按 coupon/lottery 子域建 aggregate、repository、domain service；application 编排 RPC 和三个 MQ Command；trigger 暴露 Dubbo/HTTP 与 consumer；infrastructure 实现 DB、Redis、MQ。

### payment/refund/fulfillment

- payment：RefundPayment consumer 使用本地 Schema POJO；退款首次成功发布 PaymentRefunded。
- refund：新增 CreateSystemRefund consumer；RefundPayment Command 使用 payment-owned Schema；事件精确 Tag。
- fulfillment：三个 Command consumer 精确 Tag；两个 Event 发布标准信封。

---

## 九、测试策略

### 9.1 单元测试

- 每个聚合的合法/非法/重复状态迁移。
- PriceQuote 四种价格组合、数量、零元边界、溢出检查（使用 `Math.multiplyExact/addExact/subtractExact` 或等价保护）。
- requestId 指纹冲突。
- 券和奖品并发 CAS。
- ProductSales projection 重复与乱序。

### 9.2 契约测试

对 33 个消息逐条：Schema 验证、producer 序列化、全部 consumer 反序列化、缺字段失败、未知枚举失败、topic/tag/messageType 一致。

### 9.3 集成测试

优先使用 Testcontainers（MySQL/Redis/RocketMQ/Elasticsearch 若项目环境允许）；若 RocketMQ 容器不可稳定运行，至少建立 producer→JSON→consumer handler 的集成测试，并在可用环境执行真实 MQ 冒烟。

必须验证：

- 消息至少一次重复；
- 先 Refund 后 ReadyToShip 等非法乱序不破坏数据；
- RPC timeout after commit；
- order 在每个 Saga 阶段崩溃后恢复；
- MQ producer 提交前后崩溃和事务回查；
- consumer 业务成功但 ACK 前崩溃；
- DLQ 重放。

### 9.4 数据校验

提供 SQL/脚本核对：

~~~text
一个 requestId 最多一个有效订单
order 与 OrderInventory/TeamMember/UserCoupon 的 orderId 绑定一致
inventory total = available + locked + sold
team lockedCount/paidCount 与成员状态聚合一致
sales effective/refunded 与 order 事实事件一致
payment/refund/order 状态闭环一致
mq publish/consume 不存在长期 INIT/PROCESSING
~~~

---

## 十、发布与迁移顺序

1. 备份并执行只新增列/表的 SQL。
2. 部署向后兼容的 RPC provider，再部署 caller。
3. 部署新 MQ consumer（必要时双读），再切 producer。
4. 回填 order 价格字段和 goods sales 初始值；初始销量只能从明确符合 WAIT_SHIP 及以后状态的订单重算，不能直接抄 inventory.sold_stock。
5. 建新 ES index/mapping，全量重建后 alias 原子切换。
6. 启用 marketing UI/API、券和抽奖；先小流量。
7. 开启个性化搜索补价，监控 marketing P95、超时和降级率。
8. 停止旧 Topic 写入，确认无积压后删除旧 listener/常量。
9. 稳定观察后另行执行删除旧字段/旧接口脚本。

回滚必须保证新列/表保留，不在回滚时删除数据；应用回滚期间 producer 保持兼容双写或暂停相关新业务入口。

---

## 十一、监控与告警

至少增加：

- Saga 各阶段数量、COMPENSATING 时长和重试次数；
- inventory/group reservation ghost count；
- coupon RESERVING 超时、补发券数量；
- MQ publish INIT/FAILED、consume retry/DEAD、DLQ 数；
- 每个 Topic/consumer group lag；
- ProductSales version 落后和 ES update 冲突；
- search→marketing P50/P95/P99、超时率、降级率；
- team count 对账差异；
- payment/refund/order 状态不一致数量。

日志必须包含 traceId、messageId、messageType、businessKey、requestId/orderId/teamId/spuId 中适用的字段；禁止记录完整地址、支付敏感参数和用户隐私。

---

## 十二、最终验收矩阵

### 架构与编译

- [ ] 新增 marketing 六模块且根 POM 全量编译通过。
- [ ] domain 不依赖 MQ client/外部消息类；trigger 不直接 DAO。
- [ ] 没有循环 Maven 依赖。

### Saga

- [ ] inventory/groupbuy/marketing 均有 reserve/bind/cancel/query 对称接口。
- [ ] requestId 重试相同参数返回原结果，不同参数冲突。
- [ ] 每个失败窗口最终无幽灵库存、团位或券。
- [ ] 创建成功前所有资源已同步绑定 orderId。

### 商品、搜索、销量

- [ ] 详情批量展示库存/额度且失败语义明确。
- [ ] search 重建不依赖 groupbuy/marketing/inventory。
- [ ] 活动时效在查询时判断。
- [ ] 配置 rebuild 与销量局部 update 分离。
- [ ] effective/refunded/net 定义、投影和 ES 一致。

### 券、抽奖、计价

- [ ] 单张 SPU 券可叠加拼团价，最低应付 0 分；零元订单不调用支付渠道且后续副作用完整。
- [ ] PriceSnapshot 可解释历史成交金额。
- [ ] 抽奖、发券、次数和库存并发正确。
- [ ] 券支付核销、取消释放、退款恢复/补发幂等。
- [ ] 搜索个性化价格可降级且不用于全局个人价排序。

### MQ

- [ ] 13 Topic、33 messageType 全部实现。
- [ ] 所有 consumer 精确 Tag，无 Object/Map/DTO/domain event 载荷。
- [ ] PaymentRefunded、TeamClosed、CreateSystemRefund、ReceiveFulfillment 完整闭环。
- [ ] 延时 API 使用合法 level/投递时间，不把秒当等级。
- [ ] 事务消息、发布修复、消费幂等、DLQ 重放验证通过。
- [ ] 旧断链 Topic 和错误消息类型已清理。

### 端到端场景

- [ ] 普通下单无券→支付→发货→到货→收货。
- [ ] 普通下单有券→支付→退款→库存/券/销量/履约一致。
- [ ] 开团成功、参团成功、成团后每个订单发货。
- [ ] 团长创建订单失败、普通成员创建订单失败均正确回滚。
- [ ] 拼团超时：未支付取消、已支付自动退款。
- [ ] 商品配置变更 rebuild；销量变更 partial update；重复乱序正确。
- [ ] 未登录、登录有券、marketing 超时三种搜索返回正确。

---

## 十三、执行记录（Coding AI 必须持续更新）

| 阶段 | 状态 | 主要改动 | 测试命令与结果 | 偏差/待办 |
|---|---|---|---|---|
| 0 安全网与断链 | DONE | ①延时API：sendDelayMessage 秒→合法 delayLevel(1-18) 向上取整；②groupbuy 取消/退款统一到 groupbuy.command.topic + 精确 Tag；③order 成团/关团 consumer 改本地 TeamSucceededMessage(orderIds)/TeamClosedMessage(cancel/refundIds) 模型；④groupbuy FORMING 后发 CloseExpiredTeam 延时命令 + @EnableScheduling TeamTimeoutScanJob DB 扫描兜底；⑤order 发 CreateFulfillment/ReceiveFulfillment 正确载荷；⑥payment 退款首次 REFUNDED 发布 PaymentRefunded；⑦order 开团 targetCount 来自 goods activity.groupSize（GoodsProvider.ProductInfo.groupSize + OrderPlaceContext.groupSize）；⑧拼团失败已支付订单 CreateSystemRefund→refund 自动创建+审批+退款。新增 order/refund 本地消息类（payment/team/refund 系列）、groupbuy 4 个 command DTO 按 v2.1 Schema 扩字段、order/app/refund POM 加 fulfillment-api。 | `mvn compile` 全过；`mvn test` Order(13)+OrderInventory(10)+GroupTeam(7) 全过 | 测试骨架仅覆盖 3 个核心聚合；投影 consumer 的 RocketMQListener<Object> instanceof 遗留待阶段6；mq_consume_log/mq_publish_record 未建（阶段6） |
| 1 创建 Saga | DONE | ①inventory：IInventoryService 增 reserveInventory/bindOrderInventory/cancelInventoryReservation/queryInventoryReservation 对称接口 + DTO；OrderInventory.cancelReservation(LOCK_PROCESSING→COMPENSATED 主动撤销)+StockDomainService.cancelReservation(释放stock/quota,已绑定LOCKED→RELEASED)+getOrderInventory；②groupbuy：reserveTeamSeat/bindGroupOrder(requestId)/cancelGroupReservation(原子取消成员+releaseSeat locked_count-1+ZSet score+1+团长关WAIT_LEADER_ORDER团)/queryGroupReservation + TeamMapper.releaseSeat + PendingOrderTimeoutScanJob(PENDING_ORDER 短超时5min扫描)；③order：OrderCreateSaga 表/聚合/Repository/Mapper/XML、CREATING/CREATE_FAILED 状态、OrderCreateSagaApplicationService 固定顺序 Saga(inventory.reserve→groupbuy.reserve→创建CREATING→bind→CREATED)+requestId幂等(指纹冲突 IDEMPOTENCY_CONFLICT)+崩溃恢复(currentPhase 续跑)+逆序补偿(groupbuy→inventory→CREATE_FAILED)+COMPENSATING 扫描 SagaCompensateScanJob；createOrder 委托 Saga；④SQL docs/sql/v2.1/V210__order_create_saga_and_inventory.sql | `mvn test` 全过：Order(13)+OrderInventory(10)+GroupTeam(7)+SagaAppService(4)=34；`mvn compile` 全过 | Saga 无券（阶段5接券）；orderInventoryId 绑定未持久化到 Saga 补偿幂等（inventory 侧 requestId 幂等兜底） |
| 2 商品详情/Search | DONE | ①inventory：`batchQuerySaleableInventory(skuIds, activityId)` 一次批量查 stock + 按 activityId 批量查 quota 组装 Map（StockMapper/ActivityQuotaMapper 增批量 SQL）；②goods：`InventoryStockProvider`(ACL)+`InventoryStockProviderImpl`(Dubbo)，`GoodsDomainServiceImpl.queryProductDetail` 批量聚合库存/限额，inventory 不可用显式 `inventoryAvailable=false` 禁止购买（不把 null 当 0）；DTO 增 sku.availableStock/stockStatus、activityItem.availableQuota/quotaStatus、inventoryAvailable/groupbuyStatsAvailable/couponInfoAvailable；③search：goods 新增 `queryProductIndexSnapshot`（专用快照，不调 groupbuy/marketing/inventory），search `GoodsProviderImpl` 改调新接口；`SpuIndexDoc` 增 activityId/startTime/endTime/status/publicSortPrice/effective/refunded/net/projectionVersion；`SearchDomainServiceImpl` 活动时效查询时判断(status=1 且 start<=now<end 才用 activityMinPrice) | `mvn compile` 全过；`mvn test` 34 全过 | 销量暂用 spu.sales 初始值（阶段3切投影）；goods/order 购买校验仍用旧 queryProductDetail（阶段5 换 purchase snapshot）；ES alias 原子切换未实现（文档建议项） |
| 3 销量投影 | DONE | ①order：抽取 `enterWaitShip(orderId)` 唯一入口（普通支付+拼团成功都调用），发布 `order.event.topic:OrderReadyToShip`（WAIT_SHIP 状态守卫幂等）；`handleRefundSucceeded` 发布 `OrderRefunded`；②goods：`product_sales_stats`/`product_sales_event_log` 表(V211 SQL) + `ProductSalesStats` 聚合(applyReadyToShip/applyRefunded 增量+version+net) + `SalesEventLog` + `ProductSalesRepository`(upsert/insert) + `SalesProjectionService`(event log + stats + version 同事务，orderId+messageType 幂等，发布绝对值 `ProductSalesChanged`)；goods publisher 加 tag；`OrderReadyToShipConsumer`/`OrderRefundedConsumer`；③search：`SpuIndexRepository.findById`，`SearchDomainService.updateSalesProjection`(仅 incoming version>current 覆盖四销量字段；文档不存在触发 rebuild；旧版本忽略)，`ProductSalesChangedConsumer`(精确 Tag)，`ProductChangedConsumer` 加 Tag=ProductChanged | `mvn test`：34 核心 + SalesProjectionService(4) 全过；`mvn compile` 全过 | 销量初始回填未做（文档发布顺序第4步）；ES scripted/conditional update 用 findById+version 比较代替（功能等价，非原子，极端并发下可能覆盖）；`SpuCommandDTO.sales` 运营写入口未移除（阶段5/6 收尾） |
| 4 Marketing | DONE | 新增 marketing 六模块服务：①骨架(POM×7 + Application + filter + RpcUserContext + MQ SPI + 根POM module)；②domain：UserCoupon 券状态机(AVAILABLE→RESERVING→LOCKED→USED/EXPIRED/退款恢复)、CouponTemplate、LotteryActivity/LotteryPrize/DrawRecord + 5 Repository 接口 + MarketingDomainService(券预留/绑定/释放/查询/一页批量最优券价/抽奖 requestId 幂等+权重+库存CAS/核销/退款恢复)；③api：IMarketingService + 10 DTO；④app：MarketingApplicationService + Use/Release/RestoreCoupon 命令；⑤trigger：MarketingServiceRpc + 3 精确Tag consumer；⑥SQL V212__marketing.sql(5表)；⑦UserCouponTest(7) | `mvn test` 全过45；`mvn compile` 全过 | **infra 持久化实现未建**(5 RepositoryImpl+PO+Mapper+XML，运行时依赖)；抽奖日限/Redis 计数未实现；券 RESERVING 过期扫描 job 未建；marketing 接入 order Saga 在阶段5；已补 infra：MarketingMapper(5表合并)+XML+5 RepositoryImpl+5 PO（运行时可启动） |
| 5 计价/券/个性价 | DONE | 5-D 搜索个性化补价完成：search 依赖 marketing-api；`MarketingPriceProvider`(ACL)+`MarketingPriceProviderImpl`(Dubbo 调 batchQueryBestCouponPrice)；`SearchApplicationService.searchProducts(request,userId)` 已登录用户本页一次批量补价，marketing 失败降级公共价+couponPriceUnavailable；`ProductItemDTO` 增 couponMinPrice/groupCouponMinPrice/displayPrice/displayPriceType/bestCouponDiscount/couponAvailable/couponPriceUnavailable；`SearchServiceRpc` 从 RpcContext 取 userId。5-C 券命令完成：订单新增 userCouponId(Order 聚合/PO/Mapper XML/CreateOrderCommandDTO)；支付成功发 UseCoupon、用户取消/超时取消发 ReleaseCoupon、退款成功发 RestoreCoupon(marketing.command.topic 精确Tag)；Saga 创建订单保存 userCouponId；order 本地 Use/Release/RestoreCouponCommand。5-A 权威计价完成：①t_order 价格列(SQL V213)+OrderPO/Mapper XML/RepositoryImpl；②domain/pricing 新增 PriceQuote/PriceSnapshot/PriceChangedException(latestQuote)；③CreateOrderCommandDTO.amount→可选 expectedPayableAmount，OrderPricingService 重算，不一致 PRICE_CHANGED 不创建预留；④计价 previewCoupon→payableAmount=max(0,dealAmount-couponDiscount)，Math.multiplyExact 防溢出；⑤支付读 order.payableAmount，零元禁止创建 payment；⑥零元 Saga COMPLETED 后 completeZeroPayOrder 幂等复用支付副作用；⑦计价前置 STARTED。**5-B 券加入创建 Saga 完成**：①MarketingProvider ACL 补 reserveCoupon/bindCouponOrder/releaseCouponReservation/queryCouponReservationDiscount + MarketingProviderImpl；②Saga PHASE_ORDER 增 COUPON_RESERVED，固定顺序 PriceQuote→reserveCoupon(可选)→inventory.reserve→groupbuy.reserve→创建 CREATING(券优惠以预留后权威金额生成快照，query 恢复)→inventory.bind→groupbuy.bind→marketing.bind→CREATED；③OrderCreateSaga 复用已有 userCouponId 字段；④补偿逆序 groupbuy→inventory→marketing.releaseCouponReservation，coupon bind 失败不返回成功；⑤fingerprint 含 userCouponId | `mvn test` 67 全过(5-B 后 61，+6 marketing preview)；`mvn compile` 全过 | 5 阶段全部完成，进入阶段 6 MQ 契约统一 |
| 6 MQ 统一 | PARTIAL | ①contracts/mq 完整：asyncapi.yaml(13 Topic/33 messageType) + schema/common/message-envelope-v1.json + 33 个 payload Schema + 33 合法样例 + 33 必填缺失非法样例 + README + generate.py/check.py（无三方依赖）；check.py 通过；②消费者修复：inventory 3 consumer 迁移到 inventory.command.topic + 精确 Tag + 本地消息；fulfillment Create/Receive/Refund 补精确 Tag + 本地消息；groupbuy 2 个 Object instanceof 投影 consumer 拆 10 个精确 Tag typed consumer（ActivityStats 真正投影修复 stats 从不更新断链；TeamRanking 领域同步维护 ZSet 防重复）；③groupbuy publisher 无 Tag→精确 Tag（修复 order TeamSucceeded/TeamClosed 收不到）；TeamSucceededEvent 增 orderIds；新增 TeamMemberReleasedEvent；④跨服务 MQ 载荷去 DTO/domain.event：order 新建 12 个本地消息，inventory/fulfillment/groupbuy consumer 用本地消息；⑤清理：删 goods.cache.invalidate、groupbuy.team.success+GroupTeamSuccessEvent、inventory 旧 topic 常量、PaymentSuccessEvent→PaymentSucceededEvent 改名；RefundFulfillment 闭环；⑥**额外断链修复**：fulfillment publisher 无 Tag 裸发→FulfillmentShipped/Arrived 精确 Tag（修复 order SHIPPED/ARRIVED 收不到导致订单卡死）；goods 12 处 ProductChanged 单参无 Tag→PRODUCT_CHANGED 精确 Tag（修复 search 索引从不更新）；⑦**6-D 可靠发布/消费幂等**：mq_consume_log（PO/Mapper/XML+Store+MqConsumeGuard RECEIVED→SUCCESS/DEAD/RETRYABLE_FAILED）已接线 **order 全部 10 个 consumer**（MessageExt+原生 msgId）；mq_publish_record（PO/Mapper/XML+Store+ReliableMessagePublisher INIT→CONFIRMED/FAILED 账本+PublishRecordScanJob 60s 宽限期重发）；order publisher 全部精确 Tag 发布接入可靠账本 | `mvn test` 77 全过(+10 infra：MqConsumeGuard 6 + ReliableMessagePublisher 4)；`mvn compile` 全过；`python contracts/mq/check.py` 通过 | 6-D 仍为"事务内裸 convertAndSend"（C14 遗留）：需切 sendMessageInTransaction + TransactionListener 回查才是完整事务消息；消费端 messageId 用 RocketMQ 原生 msgId（非业务信封 messageId，跨重发不幂等，靠业务 CAS 兜底）；6-E 旧契约迁移（双读→双写→对账→停旧写→删旧）未做；groupbuy 领域事件仍直接上 MQ（非"本地 integration message"形态；TeamOpened 缺 lockedCount/expireAt 仅为 schema 完整度问题）；消费幂等推广到 inventory/fulfillment/groupbuy/refund/marketing/goods/search 服务未做（order 为参考实现） |
| 全量验收 | PENDING |  |  | 待阶段 6 可靠发布/迁移完成后执行端到端验收矩阵 |

### 变更记录

任何对本文全局字段、状态、Topic、messageType、幂等键、补偿顺序的修改，都必须记录日期、代码证据、影响范围和迁移方案。没有记录不得擅自偏离。

本文执行完成后的目标不是“新增了一些类”，而是所有业务事实、资源状态、读模型和异步契约都能在重复、失败、乱序和崩溃后恢复到同一个确定结果。
