# group-buy-market v2.1 MQ 通信与契约全景

> 文档状态：v2.1 目标态基线。本文同时记录当前代码问题、目标消息拓扑、唯一逻辑契约和迁移验收规则。
>
> 上游决策：`v2.1架构评估与演进路线.md`。
>
> 契约原则：采用“Schema 强契约 + Java 弱耦合”。本文修订《MQ消息契约统一修改准则》中“消费者必须依赖生产者 API Java 类”的要求；其他 Event/Command、分层、定义权和兼容性原则继续有效。

---

## 一、本文边界与结论

本文覆盖 v2.1 中所有已存在和计划新增的 RocketMQ 异步通信，包括跨服务事件、跨服务命令、同服务延时命令、消费者投影、幂等、重试、顺序、死信、对账和迁移。同步 RPC（库存/团位/券预留与 orderId 绑定、查询接口、搜索补价）不属于 MQ，但会在链路图中标明边界。

最终结论：

1. 一个 Topic 可以承载同一服务的一组 Event 或 Command，但每个消费者必须指定精确 Tag；禁止同 Topic 无 Tag 过滤后再靠 Java 类型猜消息。
2. `messageType + schemaVersion + Schema` 是唯一线上契约；生产者和消费者的 Java 类可以不同。
3. Event 的 Schema 归事实发生方，Command 的 Schema 归处理方；任何跨服务载荷都不能直接使用 `domain.event` 或 RPC DTO。
4. 所有消息使用统一信封、金额统一为分、时间统一为 Unix epoch 毫秒、ID 不做隐式字符串/数值互转。
5. 消费语义为至少一次。每个消费者必须同时具备消息级幂等和业务状态机/CAS 幂等。
6. orderId 首次绑定 inventory、groupbuy、marketing 仍走同步 RPC；MQ 只负责订单创建完成后的状态通知、延时任务和修复。
7. v2.1 目标态共有 13 个 Topic、33 个逻辑消息：17 个 Event、16 个 Command。

---

## 二、当前代码扫描结果

### 2.1 当前实际 Topic

| 当前 Topic | 当前用途 | 主要问题 |
|---|---|---|
| `goods.event.topic` | 商品变化通知 search | 直接发送 goods `domain.event.ProductChangedEvent`；无 Tag |
| `payment.event.topic` | 支付成功/预期退款成功 | order 用错误的 `OrderCancelledEvent` 接支付成功；payment 未发布退款成功；无 Tag |
| `payment.command.topic` | refund 要求 payment 退款 | refund 自己定义了一份 `RefundPaymentCommand`，而命令定义权应归 payment；无 Tag |
| `refund.event.topic` | 退款申请、同意、拒绝、成功 | 多个 order consumer 全量订阅同一 Topic，部分使用 `Map`，部分错误使用 `OrderCancelledEvent`；无 Tag |
| `groupbuy.event.topic` | 拼团投影、成团、关团 | order 用 `OrderCancelledEvent` 接 `TeamSucceededEvent/TeamClosedEvent`；投影 consumer 用 `Object instanceof`，JSON 下不会可靠恢复具体类型；无 Tag |
| `groupbuy.member.paid` | 成员已支付命令 | 单行为 Topic，和目标态命令 Topic 体系割裂 |
| `groupbuy.member.cancel` | 取消团成员命令 | 生产者发这里，消费者监听 `groupbuy.command.topic`，断链 |
| `groupbuy.member.refund` | 团成员退款命令 | 生产者发这里，消费者监听 `groupbuy.command.topic`，断链且发送了错误 DTO |
| `groupbuy.team.timeout` | 关团命令 | 有 consumer、无 producer/可靠调度源 |
| `inventory.release` | 释放库存 | 同上 |
| `inventory.refund` | 退款回库 | 同上 |
| `fulfillment.command.topic` | 创建/确认收货 | 两个 consumer 无 Tag；创建消息实际发送 `OrderCancelledEvent`；确认收货无 producer |
| `fulfillment.event.topic` | 已发货/已到货 | 两个 consumer 无 Tag，存在串消息风险 |
| `order.delay.cancel` | 未支付超时关单 | 载荷误用“已经取消”的 Event 表示“请求取消”的 Command |
| `inventory.confirm` | 确认库存 | MQ 直接复用 RPC DTO，无标准信封/Tag |

扫描未发现 user/auth 的 MQ producer 或 consumer；v2.1 也不为它们凭空增加消息。`goods.cache.invalidate` 只有常量、没有收发方，应删除而不是注册为契约；`groupbuy.team.success` 只有旧事件类和 topicMapping，未发现实际构造发送点，目标态由 `groupbuy.event.topic:TeamSucceeded` 取代。

### 2.2 当前必须修复的运行时问题

| 编号 | 问题 | 后果 | v2.1 处理 |
|---|---|---|---|
| C01 | 同一 Topic 多个消费者没有 `selectorExpression` | 每种消息会被所有消费组接收，错误反序列化或错误推进状态 | 所有 consumer 按 Tag 精确订阅 |
| C02 | `PaymentSuccessConsumer` 接收 `OrderCancelledEvent` | 字段碰巧有 orderId 也掩盖语义错误 | 改为本地 `PaymentSucceededMessage`，匹配 Schema |
| C03 | 成团/关团消费者接收 `OrderCancelledEvent` | 成团无 orderId、关团是 orderId 列表，链路失败 | 改为 `TeamSucceededMessage`/`TeamClosedMessage` |
| C04 | fulfillment 创建发送错误 Event | 仅靠共有 orderId 松散工作，后续字段立即破坏 | 发送 `CreateFulfillment` Command 契约 |
| C05 | payment 退款成功不发事件 | refund 永远无法由 REFUNDING 收尾到 SUCCESS | payment 发布 `PaymentRefunded` |
| C06 | groupbuy cancel/refund Topic 不一致 | 消息永远到不了 consumer | 统一到 `groupbuy.command.topic` + Tag |
| C07 | groupbuy 超时无生产者 | 团不会准时关闭 | FORMING 后发送延时 `CloseExpiredTeam`，DB 扫描兜底 |
| C08 | `ReceiveFulfillment` 无生产者 | order 和 fulfillment 收货状态不一致 | order 确认收货后发送 Command |
| C09 | refund 事件 consumer 混用 `Map`/错误类 | 缺字段时静默 null，无法契约测试 | 每条消息一个本地 POJO，Schema 校验 |
| C10 | `domain.event` 直接上 MQ | 内部领域模型变更会破坏外部协议 | application 装配 integration message |
| C11 | MQ 复用 RPC `*CommandDTO` | 接口模型和异步契约共同演进、语义混淆 | MQ 使用 `*Command`/本地 `*Message`，DTO 只用于 RPC/HTTP |
| C12 | 延时发送把 `900` 当 `delayLevel` | RocketMQ Spring 的第四参数是延时等级，不是秒数 | 配置合法 delay level，或使用支持任意时刻的定时消息 API；封装 `DelayPolicy` |
| C13 | 拼团失败的已支付订单只标 REFUNDING | 没有创建并执行系统退款 | order 发送 `CreateSystemRefund` Command 给 refund |
| C14 | 事务内直接 `convertAndSend` | 本地回滚但消息已发、或提交后进程崩溃消息未发 | RocketMQ 事务消息为主，业务对账任务修复多消息扇出 |
| C15 | 当前仓库没有 MQ 契约测试 | 编译通过不代表 JSON 可互通 | 新增 JSON Schema、样例和双端测试 |

---

## 三、统一契约规范

### 3.1 标准信封

所有消息的线上 JSON 必须是以下结构，禁止继续发送裸 payload：

~~~json
{
  "messageId": "01J...",
  "messageType": "OrderReadyToShip",
  "schemaVersion": 1,
  "source": "order",
  "occurredAt": 1786000000000,
  "requestedAt": null,
  "traceId": "trace-id",
  "businessKey": "ORDER:10001",
  "payload": {}
}
~~~

规则：

- Event 必填 `occurredAt`，`requestedAt` 为 null；Command 相反。
- `messageId` 全局唯一，推荐 UUID/ULID 字符串；重试同一个逻辑消息不得生成新 ID。
- `messageType` 不带 `Event`/`Command` 后缀，且必须与 Tag 一致。
- `schemaVersion` 为正整数；v2.1 全部从 1 开始。
- `source` 使用服务短名：`order/payment/refund/groupbuy/inventory/fulfillment/goods/search/marketing`。
- `businessKey` 用于日志、顺序键和排查，不替代 `messageId` 幂等。
- payload 禁止嵌套领域聚合、PO、异常对象或任意 `Object/Map`。

### 3.2 类型与单位

| 类型 | 规则 |
|---|---|
| 金额 | JSON integer，Java `Long`，单位分；字段名以 `Amount` 结尾 |
| 数量 | JSON integer，Java `Integer`；必须非负，业务增量可为负时显式命名 `deltaQuantity` |
| 时间 | JSON integer，Java `Long`，Unix epoch 毫秒；字段名以 `At`/`Time` 结尾 |
| ID | 业务主键保持当前 Long；消息/请求/退款编号使用 String；禁止接收端猜测转换 |
| 布尔 | JSON boolean；禁止 0/1 与字符串 true/false 混用 |
| 枚举 | 大写字符串；消费者遇到未知值必须记录并进入不可重试死信，不得当默认业务值 |
| 可空 | Schema 显式声明；所有关键主键、幂等键、数量均不可空 |

### 3.3 Topic、Tag 与消费组

- Event Topic：`{owner}.event.topic`。
- Command Topic：`{handler}.command.topic`。
- 延时命令仍属于目标服务 Command；order 未支付关单使用独立 `order.delay.command.topic`，便于运维隔离。
- Tag 与 `messageType` 完全相同。
- 每个“服务 + 消息类型 + 业务处理器”使用独立 consumer group。
- 禁止 `RocketMQListener<Object>`、裸 `Map`、一个 consumer 手工 switch 多种消息。

消费者注解目标形态：

~~~java
@RocketMQMessageListener(
    topic = MqTopics.GROUPBUY_EVENT,
    selectorExpression = MqTags.TEAM_SUCCEEDED,
    consumerGroup = "order-team-succeeded-v1"
)
~~~

### 3.4 Java 模型与 Schema 所有权

采用自治模式：

~~~text
contracts/mq/schema/...       唯一逻辑契约
producer application/message  生产者本地 Event/Command 类
consumer trigger/mq/message   消费者本地 Message 类
~~~

- Java 类无需同包同名，但字段必须能通过同一 Schema。
- Event Schema 由事件 owner 维护；Command Schema 由 handler 维护。
- 本地 `domain.event` 只能在服务内部传播；对外发布前必须映射。
- RPC API DTO 与 MQ Message 完全分离。

### 3.5 演进规则

兼容变更：新增非必填字段、枚举新增但消费者已有 UNKNOWN/拒绝策略、放宽最大长度。兼容变更只更新 Schema 小版本说明，`schemaVersion` 可保持。

破坏性变更：删除/重命名必填字段、改变类型/单位/语义、改变消息触发时机。必须新建 `messageType` 或 `schemaVersion=2`，双写、双读、回放验证后再下线 v1，禁止原地修改。

---

## 四、v2.1 Topic 注册表

| Topic | 类型 | Owner/处理方 | Tags |
|---|---|---|---|
| `goods.event.topic` | Event | goods | `ProductChanged`, `ProductSalesChanged` |
| `order.event.topic` | Event | order | `OrderReadyToShip`, `OrderRefunded` |
| `payment.event.topic` | Event | payment | `PaymentSucceeded`, `PaymentRefunded` |
| `refund.event.topic` | Event | refund | `RefundApplied`, `RefundApproved`, `RefundRejected`, `RefundSucceeded` |
| `groupbuy.event.topic` | Event | groupbuy | `TeamOpened`, `TeamJoined`, `TeamMemberReleased`, `TeamSucceeded`, `TeamClosed` |
| `fulfillment.event.topic` | Event | fulfillment | `FulfillmentShipped`, `FulfillmentArrived` |
| `inventory.command.topic` | Command | inventory | `ConfirmInventory`, `ReleaseInventory`, `RefundInventory` |
| `groupbuy.command.topic` | Command | groupbuy | `MarkGroupMemberPaid`, `CancelGroupMember`, `RefundGroupMember`, `CloseExpiredTeam` |
| `fulfillment.command.topic` | Command | fulfillment | `CreateFulfillment`, `ReceiveFulfillment`, `RefundFulfillment` |
| `payment.command.topic` | Command | payment | `RefundPayment` |
| `refund.command.topic` | Command | refund | `CreateSystemRefund` |
| `marketing.command.topic` | Command | marketing | `UseCoupon`, `ReleaseCoupon`, `RestoreCoupon` |
| `order.delay.command.topic` | Command | order | `CancelUnpaidOrder` |

不再使用：`inventory.confirm`、`inventory.release`、`inventory.refund`、`groupbuy.member.paid`、`groupbuy.member.cancel`、`groupbuy.member.refund`、`groupbuy.team.timeout`、`order.delay.cancel`、`groupbuy.team.success`。未实际形成通信的 `goods.cache.invalidate` 常量也删除。迁移期可以双写，但目标态必须删除旧常量与监听器。

---

## 五、Event 契约全表

下表中的“字段”仅指 payload；所有消息还必须带标准信封。

| messageType / Tag | Topic | 生产者 | 消费者与消费组 | payload 必填字段 | 触发时机 / 幂等业务键 |
|---|---|---|---|---|---|
| `ProductChanged` | goods.event.topic | goods | search / `search-product-changed-v1` | `spuId:Long`, `changeType:String` | SPU/SKU/Activity/ActivityItem 配置提交后；messageId 幂等，重复 rebuild 读取 goods 当前最新快照 |
| `ProductSalesChanged` | goods.event.topic | goods | search / `search-product-sales-changed-v1` | `spuId`, `effectiveSaleQuantity:Long`, `refundedQuantity:Long`, `netSaleQuantity:Long`, `projectionVersion:Long` | goods 销量投影成功后；按 version 只接受更新值 |
| `OrderReadyToShip` | order.event.topic | order | goods / `goods-order-ready-to-ship-v1` | `orderId`, `spuId`, `skuId`, `activityId?`, `orderType`, `quantity` | 订单首次 CAS 进入 WAIT_SHIP；`orderId+messageType` |
| `OrderRefunded` | order.event.topic | order | goods / `goods-order-refunded-v1` | `refundId:String`, `orderId`, `spuId`, `skuId`, `activityId?`, `orderType`, `quantity` | 订单首次进入 REFUNDED；`refundId+orderId` |
| `PaymentSucceeded` | payment.event.topic | payment | order / `order-payment-succeeded-v1` | `paymentNo:String`, `orderId`, `paidAmount:Long`, `channel:String`, `paidAt:Long` | 支付渠道回调首次把支付单 CAS 到 SUCCESS；`paymentNo` |
| `PaymentRefunded` | payment.event.topic | payment | refund / `refund-payment-refunded-v1` | `refundNo:String`, `orderId`, `paymentNo:String`, `refundAmount:Long`, `refundedAt:Long` | payment 退款首次成功；`refundNo` |
| `RefundApplied` | refund.event.topic | refund | order / `order-refund-applied-v1` | `refundId`, `refundNo`, `orderId`, `userId` | 用户退款单首次创建；`refundNo` |
| `RefundApproved` | refund.event.topic | refund | order / `order-refund-approved-v1` | `refundId`, `refundNo`, `orderId`, `userId`, `approveUserId` | 退款首次审批通过；`refundNo` |
| `RefundRejected` | refund.event.topic | refund | order / `order-refund-rejected-v1` | `refundId`, `refundNo`, `orderId`, `userId`, `rejectReason` | 退款首次拒绝；`refundNo` |
| `RefundSucceeded` | refund.event.topic | refund | order / `order-refund-succeeded-v1` | `refundId`, `refundNo`, `orderId`, `userId`, `refundAmount` | refund 收到 PaymentRefunded 并首次到 SUCCESS；`refundNo` |
| `TeamOpened` | groupbuy.event.topic | groupbuy | groupbuy 排名投影 / `groupbuy-team-ranking-opened-v1`；统计 / `groupbuy-activity-stats-opened-v1` | `teamId`, `activityId`, `skuId`, `leaderUserId`, `targetCount`, `lockedCount`, `expireAt` | 团长订单绑定、团队 WAIT_LEADER_ORDER→FORMING 后；不是占位创建时 |
| `TeamJoined` | groupbuy.event.topic | groupbuy | 排名投影 / `groupbuy-team-ranking-joined-v1`；统计 / `groupbuy-activity-stats-joined-v1` | `teamId`, `teamMemberId`, `activityId`, `skuId`, `userId`, `lockedCount`, `remainingSlots` | 普通成员订单绑定 PENDING_ORDER→WAIT_PAY 后 |
| `TeamMemberReleased` | groupbuy.event.topic | groupbuy | 排名投影 / `groupbuy-team-ranking-released-v1`；统计 / `groupbuy-activity-stats-released-v1` | `teamId`, `teamMemberId`, `activityId`, `skuId`, `userId`, `previousStatus`, `remainingSlots`, `reason` | 成员取消/预留补偿导致 lockedCount 回退后；previousStatus=PENDING_ORDER 时公开投影不得做“反向加回” |
| `TeamSucceeded` | groupbuy.event.topic | groupbuy | order / `order-team-succeeded-v1`；排名 / `groupbuy-team-ranking-succeeded-v1`；统计 / `groupbuy-activity-stats-succeeded-v1` | `teamId`, `activityId`, `skuId`, `teamSize`, `orderIds:Long[]` | 团首次 CAS FORMING→SUCCESS；orderIds 必须来自已绑定成员 |
| `TeamClosed` | groupbuy.event.topic | groupbuy | order / `order-team-closed-v1`；排名 / `groupbuy-team-ranking-closed-v1`；统计 / `groupbuy-activity-stats-closed-v1` | `teamId`, `activityId`, `skuId`, `reason`, `cancelOrderIds:Long[]`, `refundOrderIds:Long[]` | 团首次超时/取消关闭；两个列表不可为 null，可为空数组 |
| `FulfillmentShipped` | fulfillment.event.topic | fulfillment | order / `order-fulfillment-shipped-v1` | `orderId`, `logisticsCompany`, `logisticsNo`, `shippedAt` | 履约单首次 WAIT_SHIP→SHIPPED；`orderId` |
| `FulfillmentArrived` | fulfillment.event.topic | fulfillment | order / `order-fulfillment-arrived-v1` | `orderId`, `arrivedAt` | 履约单首次 SHIPPED→ARRIVED；`orderId` |

### 5.1 商品 changeType 枚举

保留当前 11 类配置变化，但统一为下列稳定值：

~~~text
SPU_CREATED / SPU_UPDATED / SPU_DELETED
SKU_CREATED / SKU_UPDATED / SKU_DELETED
ACTIVITY_CREATED / ACTIVITY_UPDATED / ACTIVITY_DELETED
ACTIVITY_ITEM_CHANGED / ACTIVITY_ITEM_DELETED
~~~

除 `SPU_DELETED` 直接删文档外，其他变化都触发 search 调用 goods 的 `queryProductIndexSnapshot(spuId)` 重建整份公共文档。销量变化不得复用 `ProductChanged`。

---

## 六、Command 契约全表

| messageType / Tag | Topic | 发送者 | 处理者与消费组 | payload 必填字段 | 业务幂等与允许状态 |
|---|---|---|---|---|---|
| `ConfirmInventory` | inventory.command.topic | order | inventory / `inventory-confirm-v1` | `orderId`, `skuId`, `activityId?`, `quantity` | orderId；仅 LOCKED→CONFIRMED，同态重复成功 |
| `ReleaseInventory` | inventory.command.topic | order | inventory / `inventory-release-v1` | `orderId`, `skuId`, `activityId?`, `quantity`, `reason` | orderId；LOCKED→RELEASED；已释放重复成功 |
| `RefundInventory` | inventory.command.topic | order | inventory / `inventory-refund-v1` | `refundId:String`, `orderId`, `skuId`, `activityId?`, `quantity` | refundId；CONFIRMED→REFUNDED；重复成功 |
| `MarkGroupMemberPaid` | groupbuy.command.topic | order | groupbuy / `groupbuy-member-paid-v1` | `orderId`, `teamId`, `teamMemberId`, `paidAt` | orderId；WAIT_PAY→GROUPING；重复不重复加 paidCount |
| `CancelGroupMember` | groupbuy.command.topic | order | groupbuy / `groupbuy-cancel-member-v1` | `orderId`, `teamId`, `teamMemberId`, `reason` | orderId；只允许未支付成员状态；原子回退 lockedCount 并发 Released event |
| `RefundGroupMember` | groupbuy.command.topic | order | groupbuy / `groupbuy-refund-member-v1` | `refundId`, `orderId`, `teamId`, `teamMemberId`, `reason` | refundId；GROUP_SUCCESS/GROUPING→REFUNDED，成功团不回滚 |
| `CloseExpiredTeam` | groupbuy.command.topic | groupbuy 延时发送器/扫描器 | groupbuy / `groupbuy-close-expired-team-v1` | `teamId`, `expectedExpireAt` | teamId+expireAt；只有 FORMING 且当前时间到期才关闭 |
| `CreateFulfillment` | fulfillment.command.topic | order | fulfillment / `fulfillment-create-v1` | `orderId` | orderId 唯一；重复返回已存在履约单 |
| `ReceiveFulfillment` | fulfillment.command.topic | order | fulfillment / `fulfillment-receive-v1` | `orderId`, `receivedAt` | orderId；ARRIVED→RECEIVED，同态重复成功 |
| `RefundFulfillment` | fulfillment.command.topic | order | fulfillment / `fulfillment-refund-v1` | `refundId`, `orderId`, `reason` | refundId；将可退款履约单标记 REFUNDED/CLOSED；不得回退已发货物流事实 |
| `RefundPayment` | payment.command.topic | refund | payment / `payment-refund-v1` | `refundNo`, `orderId`, `refundAmount`, `refundReason` | refundNo；调用渠道前后都可重试并查询渠道结果 |
| `CreateSystemRefund` | refund.command.topic | order | refund / `refund-create-system-v1` | `requestId:String`, `orderId`, `userId`, `refundAmount`, `reason`, `sourceBizId` | requestId；用于拼团失败等系统退款，创建后自动审批并执行 |
| `UseCoupon` | marketing.command.topic | order | marketing / `marketing-use-coupon-v1` | `orderId`, `userCouponId`, `usedAt` | orderId+userCouponId；LOCKED→USED，同态重复成功 |
| `ReleaseCoupon` | marketing.command.topic | order | marketing / `marketing-release-coupon-v1` | `orderId`, `userCouponId`, `reason` | orderId+userCouponId；LOCKED→AVAILABLE；过期则 EXPIRED |
| `RestoreCoupon` | marketing.command.topic | order | marketing / `marketing-restore-coupon-v1` | `refundId`, `orderId`, `userCouponId`, `reason` | refundId；USED→AVAILABLE/补发券，结果持久化避免重复补发 |
| `CancelUnpaidOrder` | order.delay.command.topic | order | order / `order-cancel-unpaid-v1` | `orderId`, `expectedStatus`, `deadlineAt` | orderId+deadlineAt；到期时仅 CREATED 可取消，其他状态 no-op |

Command 的发送者不得自己维护另一份“权威定义”。逻辑定义属于处理服务的 Schema 目录；发送者只维护由 Schema 验证的本地序列化类。

---

## 七、完整业务链路

### 7.1 下单创建阶段：同步 Saga，不使用 MQ 首次绑定

~~~text
order requestId
  -> marketing.reserveCoupon(requestId)       可选，同步 RPC
  -> inventory.reserve(requestId)             同步 RPC
  -> groupbuy.reserve(requestId)               拼团单，同步 RPC
  -> order 创建 CREATING
  -> inventory.bindOrder(requestId, orderId)   同步 RPC
  -> groupbuy.bindOrder(requestId, orderId)    同步 RPC
  -> marketing.bindOrder(requestId, orderId)   同步 RPC
  -> order CREATED / Saga COMPLETED
  -> CancelUnpaidOrder 延时 Command
~~~

任一步失败按 groupbuy→inventory→marketing 的逆序同步补偿，失败项进入 order Saga 重试。禁止用 MQ 替代首次 bindOrder。

### 7.2 普通订单支付成功

~~~text
payment --PaymentSucceeded--> order
order: CREATED -> WAIT_SHIP
  ├─ ConfirmInventory  -> inventory
  ├─ CreateFulfillment -> fulfillment
  ├─ UseCoupon         -> marketing（有券）
  └─ OrderReadyToShip  -> goods -> ProductSalesChanged -> search
~~~

以上四个发送动作必须在状态首次变化时生成，重复 PaymentSucceeded 不得重复产生不同 messageId 的业务动作。发送状态由可靠发布记录/事务消息回查和对账任务修复。

`payableAmount=0` 的订单不创建 payment 单、不伪造 PaymentSucceeded。OrderCreateSaga 完成后由 order 的幂等零元完成入口直接复用同一状态推进和四类副作用；它与真实支付 consumer 使用同一个订单状态 CAS，因此不会重复完成。

### 7.3 拼团支付、成团与失败

~~~text
payment --PaymentSucceeded--> order: CREATED -> WAIT_GROUP
  ├─ MarkGroupMemberPaid -> groupbuy
  └─ UseCoupon           -> marketing（有券）

groupbuy 达标 --TeamSucceeded(orderIds)--> order
每个 WAIT_GROUP order -> WAIT_SHIP
  ├─ ConfirmInventory
  ├─ CreateFulfillment
  └─ OrderReadyToShip

groupbuy 到期 --TeamClosed(cancelOrderIds, refundOrderIds)--> order
  ├─ 未支付订单: CANCELLED -> ReleaseInventory + ReleaseCoupon
  └─ 已支付订单: REFUNDING -> CreateSystemRefund
~~~

TeamClosed 是 groupbuy 已完成成员状态处理的事实，order 不应再给 groupbuy 回发 CancelGroupMember，避免环路。

### 7.4 用户取消与延时取消

只有 CREATED 未支付订单可以直接取消：

~~~text
order CREATED -> CANCELLED
  ├─ ReleaseInventory
  ├─ CancelGroupMember（非 TeamClosed 来源的拼团取消）
  └─ ReleaseCoupon
~~~

延时消息晚到时必须按状态 no-op，不得把 WAIT_GROUP/WAIT_SHIP 订单取消。

### 7.5 退款闭环

~~~text
refund --RefundApplied/Approved/Rejected--> order 状态投影
refund --RefundPayment--> payment
payment --PaymentRefunded--> refund
refund --RefundSucceeded--> order: REFUNDING -> REFUNDED
  ├─ RefundInventory
  ├─ RefundGroupMember（拼团）
  ├─ RefundFulfillment
  ├─ RestoreCoupon（有券）
  └─ OrderRefunded -> goods -> ProductSalesChanged -> search
~~~

order 只在 RefundSucceeded 后发下游资源回退，不能在申请/审批阶段提前回库或退券。

### 7.6 履约闭环

~~~text
order WAIT_SHIP --CreateFulfillment--> fulfillment
fulfillment 发货 --FulfillmentShipped--> order SHIPPED
fulfillment 到货 --FulfillmentArrived--> order ARRIVED
用户确认收货: order ARRIVED -> RECEIVED --ReceiveFulfillment--> fulfillment RECEIVED
~~~

---

## 八、可靠性、幂等与顺序

### 8.1 生产可靠性

项目继续采用 RocketMQ 事务消息为主方案，不引入 Seata，也不把通用 Outbox 作为主流程：

1. 本地状态变化和第一条关键消息由 `sendMessageInTransaction` 绑定。
2. 事务回查必须只读本地权威状态/发布记录，禁止回查时重新执行业务。
3. 一个状态变化需要扇出多条消息时，为每个预期副作用保存发布记录；事务消息发送结果更新记录。
4. 定时对账扫描“业务状态已完成但预期消息未确认”的记录并以原 messageId 重发。
5. 不允许在 `@Transactional` 中裸 `convertAndSend` 后假设原子性。

建议每个生产服务使用同构表 `mq_publish_record`：

~~~text
message_id PK
message_type
schema_version
topic
tag
business_key
payload_json
publish_status INIT/SENT/CONFIRMED/FAILED
retry_count
next_retry_time
last_error
create_time/update_time
~~~

它是事务消息回查和多消息扇出修复账本；业务主路径仍由 RocketMQ 事务消息提交，不允许把它退化成“定时扫表才发送”。

### 8.2 消费幂等

每个服务使用自己的 `mq_consume_log`，唯一键 `(consumer_group, message_id)`：

~~~text
RECEIVED -> PROCESSING -> SUCCESS
                     -> RETRYABLE_FAILED
                     -> DEAD
~~~

处理顺序：

1. 校验信封、messageType、schemaVersion 和 Schema；
2. 尝试插入消费日志；已有 SUCCESS 直接返回；
3. 在同一本地事务内执行业务 CAS 并把日志标 SUCCESS；
4. 可重试异常抛出给 RocketMQ；
5. 参数/版本/枚举等永久错误写 DEAD 并报警，禁止无限重试。

消费日志不能替代业务唯一键。库存退款仍需 refundId 唯一；券补发仍需 refundId 唯一；销量投影仍需 orderId+eventType 唯一。

### 8.3 顺序

- order、payment、refund、fulfillment、inventory、marketing 相关消息按 `orderId` 作为 sharding/order key。
- groupbuy 事件按 `teamId`。
- goods/search 配置与销量按 `spuId`。
- 即使使用顺序消息，消费者仍必须以状态机和 version 抵抗乱序；顺序队列不是业务正确性的唯一保证。

### 8.4 重试、死信和报警

- 短暂 DB/RPC/网络异常：抛异常重试。
- 状态尚未到达但未来可能到达：有限重试后进入 reconciliation，不无限占用消费线程。
- Schema 不兼容、必填字段缺失、未知 messageType：立即 DEAD + 报警。
- 达到 RocketMQ 最大重试进入 DLQ 后，必须保留一条可按 messageId 重放的管理入口。
- 重放不得生成新 messageId；人工“重新发起新的业务动作”才使用新 messageId。

### 8.5 延时消息

RocketMQ Spring 旧版 `syncSend(topic, message, timeout, delayLevel)` 的第四参数是等级，不是秒：

- `CancelUnpaidOrder` 15 分钟映射到明确配置的合法 delay level；
- `CloseExpiredTeam` 若 expireAt 不能被固定等级精确表达，使用支持任意投递时间的 RocketMQ 版本/API；否则采用“最近等级投递 + 消费时校验 + DB 扫描”方案；
- payload 必须带 `deadlineAt/expectedExpireAt`，消费者永远以数据库状态和当前时间为准。

---

## 九、契约文件与测试布局

目标目录：

~~~text
contracts/
└─ mq/
   ├─ asyncapi.yaml
   ├─ schema/
   │  ├─ common/message-envelope-v1.json
   │  ├─ goods/*.json
   │  ├─ order/*.json
   │  ├─ payment/*.json
   │  ├─ refund/*.json
   │  ├─ groupbuy/*.json
   │  ├─ inventory/*.json
   │  ├─ fulfillment/*.json
   │  └─ marketing/*.json
   ├─ examples/{messageType}-v1.json
   └─ README.md
~~~

每条消息必须具备：

- Schema 文件；
- 一个最小合法样例；
- 一个完整合法样例；
- 必填字段缺失的非法样例；
- owner 端序列化测试；
- 每个 consumer 端反序列化 + Schema 测试；
- topic/tag/messageType 三者一致性测试。

CI 至少检查：

1. 所有 `@RocketMQMessageListener` 均有非 `*` Tag；
2. 不存在 `RocketMQListener<Object>`、`RocketMQListener<Map>`；
3. MQ send 调用不能发送 `*DTO` 或 `domain.event.*`；
4. 注册表中每条 Command 恰有一个处理服务，每条 Event 至少一个明确消费者；
5. 所有 Topic/Tag 都来自本服务 MQ 常量，不允许业务代码裸字符串；
6. producer 样例能被全部 consumer 本地 POJO读取。

---

## 十、旧消息到目标消息的迁移映射

| 旧发送/监听 | 目标 | 迁移动作 |
|---|---|---|
| `goods.event.topic` 裸 ProductChangedEvent | `goods.event.topic:ProductChanged` | 建集成 Event、信封、Tag；search 删除自猜契约 |
| `inventory.confirm` + DTO | `inventory.command.topic:ConfirmInventory` | 双写期 consumer 兼容旧 Topic；切流后删旧 |
| `inventory.release` + DTO | `inventory.command.topic:ReleaseInventory` | 同上 |
| `inventory.refund` + DTO | `inventory.command.topic:RefundInventory` | refundId 必填 |
| `groupbuy.member.paid` | `groupbuy.command.topic:MarkGroupMemberPaid` | 增加 teamId/paidAt |
| `groupbuy.member.cancel` | `groupbuy.command.topic:CancelGroupMember` | 修复当前断链，增加 orderId/reason |
| `groupbuy.member.refund` 且发 Cancel DTO | `groupbuy.command.topic:RefundGroupMember` | 改为正确 Schema 和 refundId |
| `groupbuy.team.timeout` | `groupbuy.command.topic:CloseExpiredTeam` | 增 producer、延时策略和扫描兜底 |
| `groupbuy.event.topic` TeamCreated | `TeamOpened` | 触发点后移到团长订单绑定成功 |
| `groupbuy.event.topic` TeamSucceeded | `TeamSucceeded` v1 | 增 orderIds，按 Tag 消费 |
| `groupbuy.event.topic` TeamClosed | `TeamClosed` v1 | order 分别处理取消与退款列表 |
| `fulfillment.command.topic` + OrderCancelledEvent | `CreateFulfillment` | 立即停止错误载荷 |
| 无 Receive producer | `ReceiveFulfillment` | order 确认收货后发送 |
| `payment.event.topic` PaymentSuccessEvent | `PaymentSucceeded` | 标准信封、金额与 Tag；order 使用正确模型 |
| 无 PaymentRefunded 发布 | `PaymentRefunded` | payment 退款成功首次状态变化发布 |
| `refund.event.topic` 多个裸事件 | 四个精确 Tag | 删除 Map/错误 Event consumer |
| `order.delay.cancel` + OrderCancelledEvent | `order.delay.command.topic:CancelUnpaidOrder` | Command 语义、合法 delay policy |

迁移顺序固定为：先部署能双读的新消费者 → producer 双写新旧 → 核对消费/业务数据 → 停旧写 → 删除旧消费者和常量。若所有服务在同一停机窗口整体发布，可省略双写，但仍必须先用契约测试验证完整矩阵。

---

## 十一、最终验收清单

- [ ] 13 个目标 Topic 和 33 个 messageType 均在 asyncapi/Schema 注册。
- [ ] 每个 consumer 精确 Tag 订阅；没有 Object/Map listener。
- [ ] producer/consumer 都不直接使用跨服务 domain event 或 RPC DTO。
- [ ] 9 个明确废弃的旧 Topic 已清理或有迁移截止点；继续沿用名称的 Topic 也已补齐标准信封和精确 Tag。
- [ ] PaymentSucceeded、PaymentRefunded、TeamSucceeded、TeamClosed、CreateFulfillment、ReceiveFulfillment 均完成真实端到端测试。
- [ ] 普通支付后 inventory/fulfillment/goods/marketing 四个副作用最终全部完成。
- [ ] 拼团成功的每个 orderId 恰好一次进入 WAIT_SHIP；拼团失败的 cancel/refund 两组订单处理正确。
- [ ] 取消、超时取消、退款重复消息均不重复释放库存、扣减团队计数、补发券或累计销量。
- [ ] ProductSalesChanged 乱序时 search 只接受较大 projectionVersion。
- [ ] 延时消息使用合法 delay level/投递时间，消费者校验 deadline 和 expectedStatus。
- [ ] 事务消息回查、发布修复、消费重试、DLQ 重放各有自动化测试。
- [ ] MQ 控制台不存在持续堆积、无消费者 Topic、持续重试或未处理死信。

完成以上项目后，才可以认定 v2.1 的 MQ 通信从“字段碰巧对得上”升级为可版本化、可测试、可恢复的正式集成契约。
