# group-buy-market MQ 全量更新 Coding 文档

> 用途：把本文原样交给 Coding AI，在同一个会话内完成当前 v2.1 项目的全服务 MQ 收口。
>
> 当前基线：33 个 messageType、13 个 Topic、40 个 Consumer 已基本接通并使用精确 Tag；但生产端仍在数据库事务中直接发 MQ，消费端幂等和乱序处理不一致，实际 Java 字段与 `contracts/mq` 仍有偏差。
>
> 本文是当前 MQ 改造的最高优先级实现基线。它覆盖旧文档中的“RocketMQ 事务消息、统一运行时 Envelope、所有服务复制消费日志状态机、复杂 DLQ/告警/重放平台”等设计。

---

## 〇、给 Coding AI 的执行协议

### 0.1 开始前必须做

1. 完整阅读本文和根目录 `Order-Service-MQ完整更新Coding文档.md`。
2. 阅读 `v2.1架构评估与演进路线.md`、`group-buy-market-v2.1-MQ通信与契约全景.md`、`PROJECT-OVERVIEW.md`，旧文档只作为业务链路线索，MQ 冲突以本文为准。
3. 扫描全仓实际 producer、consumer、Application Service、Domain Service、Repository、Mapper、SQL、配置和测试，不得只按旧文档猜代码。
4. 保存基线结果：

   ```bash
   mvn test
   python contracts/mq/check.py
   ```

5. 按阶段 M0→M7 执行。一个阶段编译和测试未通过，不得继续全仓机械复制。
6. 每完成一个服务，在本文末尾记录真实文件、SQL、测试和偏差。
7. 工作区已有的大量 v2.1 修改均属于当前项目成果，不得 reset、覆盖或回退无关代码。

### 0.2 本次架构决策

| 问题 | 最终决策 |
|---|---|
| DB 与 MQ 双写 | 所有生产服务使用 Transactional Outbox |
| RocketMQ 事务消息 | 不使用 |
| 一个事务发多个消息 | 合理；同一事务插入多条 Outbox |
| 运行时消息 Body | 各消息自己的裸业务 payload |
| 通用元数据 | 放 RocketMQ Header/User Property，稳定 messageId 同时放 KEYS |
| producer/consumer Java 类 | 各服务本地维护，不共享类型，只对齐字段 |
| Topic | 服务 Event Topic + 目标服务 Command Topic |
| Tag | 等于 messageType，Listener 精确订阅 |
| 消费幂等 | 优先业务状态机、唯一键、CAS、绝对值+version；只在增量且无业务键时使用最小去重 |
| 通用 mq_consume_log | 不全服务推广；删除 Order 当前无闭环的 Guard 使用 |
| 乱序 | 业务状态单调推进/状态未到则重试；不把 Broker 顺序当唯一正确性保证 |
| 重试 | Consumer 抛异常，使用 RocketMQ 原生重试和 DLQ |
| 运维 | 本次不建设后台、自动重放、复杂告警和监控平台 |
| contracts | 保留一份拓扑注册表 + 33 个 payload Schema + 有效代码契约测试；删除无运行价值的重复生成物 |

### 0.3 明确不做

- 不引入 Seata、Kafka 或新中间件。
- 不把同步创建 Saga 改成 MQ。
- 不新增共享 `contracts` Java 包，不让服务互相依赖消息类 JAR。
- 不强制所有消息套 `MessageEnvelope<T>`。
- 不给所有 Consumer 建 `mq_consume_log`。
- 不建设 MQ 控制台二次封装、DLQ 管理页面、自动重放、复杂指标平台。
- 不为 user/auth 凭空增加 MQ。
- 不在本次顺便升级 Spring Boot、RocketMQ、Dubbo、MyBatis 或 Java 版本。

### 0.4 完成定义

- 六个实际生产服务全部使用本地 Outbox：order、goods、groupbuy、payment、refund、fulfillment。
- 所有业务事务中不再直接发送 RocketMQ。
- 同一业务事务产生 1~N 条消息时，业务数据和全部 Outbox 一起提交/回滚。
- 当前 40 个 Consumer 已逐一裁决：删除 5 个无业务效果的 TeamRanking Consumer，其余 35 个都有明确的重复、乱序和异常处理语义。
- 关键状态机、唯一约束、CAS、销量/ES 并发问题得到修复。
- 33 个生产 payload 与消费本地类型字段、类型和单位一致。
- `contracts/mq/check.py` 不再只给出“文件存在”的虚假安全感，真实 Java 契约测试能够发现字段缺失。
- 全仓测试和契约检查通过。

---

## 一、最终 Topic 与消息注册表

### 1.1 Topic

| Topic | Tags |
|---|---|
| `goods.event.topic` | ProductChanged, ProductSalesChanged |
| `order.event.topic` | OrderReadyToShip, OrderRefunded |
| `payment.event.topic` | PaymentSucceeded, PaymentRefunded |
| `refund.event.topic` | RefundApplied, RefundApproved, RefundRejected, RefundSucceeded |
| `groupbuy.event.topic` | TeamOpened, TeamJoined, TeamMemberReleased, TeamSucceeded, TeamClosed |
| `fulfillment.event.topic` | FulfillmentShipped, FulfillmentArrived |
| `order.command.topic` | CancelUnpaidOrder |
| `inventory.command.topic` | ConfirmInventory, ReleaseInventory, RefundInventory |
| `groupbuy.command.topic` | MarkGroupMemberPaid, CancelGroupMember, RefundGroupMember, CloseExpiredTeam |
| `fulfillment.command.topic` | CreateFulfillment, ReceiveFulfillment, RefundFulfillment |
| `payment.command.topic` | RefundPayment |
| `refund.command.topic` | CreateSystemRefund |
| `marketing.command.topic` | UseCoupon, ReleaseCoupon, RestoreCoupon |

`order.delay.command.topic` 被 `order.command.topic` 替代；延时是投递属性。Topic 总数仍为 13。

### 1.2 Event 契约

| messageType | producer → consumer | payload 必填字段 | 业务幂等键 |
|---|---|---|---|
| ProductChanged | goods → search | `spuId:Long, changeType:String, occurredAt:Long` | 每次配置变化独立消息；重建本身幂等 |
| ProductSalesChanged | goods → search | `spuId, effectiveSaleQuantity:Long, refundedQuantity:Long, netSaleQuantity:Long, projectionVersion:Long, occurredAt` | `spuId+projectionVersion` |
| OrderReadyToShip | order → goods | `orderId, spuId, skuId, activityId?, orderType, quantity, occurredAt` | `orderId+messageType` |
| OrderRefunded | order → goods | `refundId:String, orderId, spuId, skuId, activityId?, orderType, quantity, occurredAt` | `refundId+orderId` |
| PaymentSucceeded | payment → order | `paymentNo:String, orderId, paidAmount:Long, channel:String, paidAt:Long` | paymentNo |
| PaymentRefunded | payment → refund | `refundNo:String, orderId, paymentNo:String, refundAmount:Long, refundedAt:Long` | refundNo |
| RefundApplied | refund → order | `refundId:Long, refundNo:String, orderId, userId, appliedAt:Long` | refundNo |
| RefundApproved | refund → order | `refundId:Long, refundNo, orderId, userId, approveUserId, approvedAt` | refundNo |
| RefundRejected | refund → order | `refundId:Long, refundNo, orderId, userId, rejectReason, rejectedAt` | refundNo |
| RefundSucceeded | refund → order | `refundId:Long, refundNo, orderId, userId, refundAmount, refundedAt` | refundNo |
| TeamOpened | groupbuy → activity stats | `teamId, activityId, skuId, leaderUserId, targetCount, lockedCount, expireAt` | teamId |
| TeamJoined | groupbuy → activity stats | `teamId, teamMemberId, activityId, skuId, userId, lockedCount, remainingSlots` | teamMemberId |
| TeamMemberReleased | groupbuy → activity stats | `teamId, teamMemberId, activityId, skuId, userId, previousStatus, remainingSlots, reason` | teamMemberId+release transition |
| TeamSucceeded | groupbuy → order/activity stats | `teamId, activityId, skuId, teamSize, orderIds:Long[]` | teamId |
| TeamClosed | groupbuy → order/activity stats | `teamId, activityId, skuId, reason, cancelOrderIds:Long[], refundOrderIds:Long[]` | teamId+close transition |
| FulfillmentShipped | fulfillment → order | `orderId, logisticsCompany, logisticsNo, shippedAt` | orderId |
| FulfillmentArrived | fulfillment → order | `orderId, arrivedAt` | orderId |

### 1.3 Command 契约

| messageType | sender → handler | payload 必填字段 | 业务幂等键 |
|---|---|---|---|
| CancelUnpaidOrder | order → order | `orderId, expectedStatus, deadlineAt` | orderId+deadlineAt |
| ConfirmInventory | order → inventory | `orderId` | orderId |
| ReleaseInventory | order → inventory | `orderId, reason` | orderId |
| RefundInventory | order → inventory | `refundId:String, orderId` | refundId |
| MarkGroupMemberPaid | order → groupbuy | `orderId, teamId, teamMemberId, paidAt` | orderId/teamMemberId |
| CancelGroupMember | order → groupbuy | `orderId, teamId, teamMemberId, reason` | orderId/teamMemberId |
| RefundGroupMember | order → groupbuy | `refundId, orderId, teamId, teamMemberId, reason` | refundId |
| CloseExpiredTeam | groupbuy → groupbuy | `teamId, expectedExpireAt` | teamId+expectedExpireAt |
| CreateFulfillment | order → fulfillment | `orderId` | orderId |
| ReceiveFulfillment | order → fulfillment | `orderId, receivedAt` | orderId |
| RefundFulfillment | order → fulfillment | `refundId, orderId, reason` | refundId+orderId |
| RefundPayment | refund → payment | `refundNo, orderId, paymentNo, refundAmount, refundReason` | refundNo |
| CreateSystemRefund | order → refund | `requestId, orderId, userId, refundAmount, reason, sourceBizId` | requestId |
| UseCoupon | order → marketing | `orderId, userCouponId, usedAt` | orderId+userCouponId |
| ReleaseCoupon | order → marketing | `orderId, userCouponId, reason` | orderId+userCouponId |
| RestoreCoupon | order → marketing | `refundId, orderId, userCouponId, reason` | refundId+userCouponId |

Inventory 的 sku/activity/quantity 由其本地 `OrderInventory` 权威记录决定。如果消费者完全不使用这些字段，从 Command Schema 删除，避免发送方提供一套可能与库存本地记录冲突的数据。本次推荐采用上表的最小字段。

所有金额单位为分，所有 MQ 时间为 epoch 毫秒。数据库内部已有 epoch 秒字段不强制迁移，但组装消息时必须转换。

---

## 二、全服务 Transactional Outbox

### 2.1 适用服务

| 服务 | 当前生产内容 |
|---|---|
| order | 2 Event、14 个下游/本地 Command |
| goods | ProductChanged、ProductSalesChanged |
| groupbuy | 5 个 Event、CloseExpiredTeam |
| payment | PaymentSucceeded、PaymentRefunded |
| refund | 4 个 Event、RefundPayment |
| fulfillment | FulfillmentShipped、FulfillmentArrived |

inventory、marketing、search 当前没有 MQ producer，不为它们创建空 Outbox。

### 2.2 数据表

每个生产服务自己的数据库创建同名 `mq_outbox`，表结构和语义必须一致。SQL 以 `Order-Service-MQ完整更新Coding文档.md` 第三章为基线，包含：

```text
message_id PK
message_type / schema_version
topic / tag / source_service
business_key / dedup_key / sharding_key
payload_json
deliver_at
status PENDING/SENT
retry_count / next_retry_time / last_error
create_time / update_time / sent_time
```

迁移建议：

```text
V215__order_mq_outbox.sql
V215__goods_mq_outbox.sql
V215__groupbuy_mq_outbox.sql
V215__payment_mq_outbox.sql
V215__refund_mq_outbox.sql
V215__fulfillment_mq_outbox.sql
```

按项目真实 SQL 目录放置；不要误以为根目录一份 SQL 会自动在六个数据库执行。

现有 `mq_publish_record/mq_consume_log` 不做破坏性 DROP。停止运行时代码使用，后续另行清理。

### 2.3 本地实现，不建共享运行时包

每个生产服务按照自己当前包结构实现同构的：

```text
OutboxMessagePublisher
OutboxDispatcher
OutboxStore
MqOutboxPO/Mapper/XML
OutboxDispatchJob
```

允许少量重复代码，不新增跨服务公共 MQ runtime 模块，不让一个服务升级阻塞其他服务独立发版。

### 2.4 事务与发送规则

1. Application/Domain 当前事务修改业务数据。
2. Publisher 在同一数据源事务插入一条或多条 `PENDING` Outbox。
3. Outbox INSERT 失败必须抛异常，让业务事务回滚。
4. 使用 Spring `afterCommit` 尽快 dispatch。
5. 定时任务每 5~10 秒扫描 `PENDING` 兜底。
6. Dispatcher 使用同步发送并确认 Broker ACK；成功后标 `SENT`。
7. 失败仍为 `PENDING`，使用简单有上限退避。
8. 重试使用同一个 Outbox `messageId`，设置到 RocketMQ KEYS 和 Header/User Property。
9. Body 发送保存的原始 payload，不添加统一 Envelope。
10. 多实例重复发送是允许的，不能依赖“绝不重复投递”。

Outbox messageId 是唯一权威投递ID。当前 payment/groupbuy/order/inventory 等模块已有的 BaseEvent.eventId/eventTime 可以为兼容暂留在 payload，但不进入新的通用幂等规则，也不能和 broker msgId 形成第二、第三套身份。新建 integration message 不再继承这类通用 BaseEvent；后续确认无消费者依赖后再单独清理历史字段。

禁止：

- `@Transactional` 方法中调用 `convertAndSend/syncSend/sendMessageInTransaction`。
- 发布记录插入失败后 catch 并继续发送。
- 扫描重发时生成新 messageId。
- 业务状态已提交但靠内存异步队列保存待发消息。

### 2.5 延时消息

- `CancelUnpaidOrder` 使用 `order.command.topic`。
- `CloseExpiredTeam` 使用 `groupbuy.command.topic`。
- Outbox 保存绝对 `deliver_at`，dispatch 时按剩余时间映射合法 delay level。
- 重试时重新计算剩余时间；到期后立即发送，不能再次完整延迟。
- Consumer 必须检查数据库状态和 `deadlineAt/expectedExpireAt`。
- 已有数据库扫描幽灵/超时任务继续保留，作为业务兜底，不与 Outbox 混成一套复杂调度平台。

---

## 三、消费者统一准则

### 3.1 Listener 的最小职责

```text
本地 POJO 接收
  → 必填字段校验
  → Application Service
  → 成功/重复 no-op 正常返回
  → 失败向外抛异常
```

- 精确 Tag 保留。
- 不再把所有 `AppException` 吞掉并写自定义 DEAD。
- null 主键、非法数量、未知枚举不能静默 return。
- 不记录一套无处处理的消费状态机。
- RocketMQ 原生重试与 DLQ 足够满足当前阶段；不建设额外运维能力。

### 3.2 四种幂等方式

| 消费场景 | 实现方式 |
|---|---|
| 业务状态变化 | 唯一业务键 + 状态判断 + CAS，只有首次改变执行副作用 |
| 订单销量等增量入库 | 先插业务事件唯一键，插入成功才做数据库原子增量 |
| ES/缓存绝对值投影 | incomingVersion 条件更新；或收到事件后重建绝对快照 |
| 支付等外部调用 | refundNo/paymentNo/requestId 作为外部和本地共同幂等键 |

只有找不到稳定业务键、又必须执行增量副作用时才增加最小 Inbox；当前审查到的主链路均可通过以上业务机制解决，不全服务建 Inbox。

### 3.3 乱序处理

- 后继事实能证明前继发生时，允许投影单调跳到更后状态，例如 FulfillmentArrived 可让 Order 从 WAIT_SHIP 直接到 ARRIVED。
- 当前状态尚未满足且后继事实不能替代前继时，抛异常让消息重试，例如 TeamSucceeded 到达时订单仍是 CREATED。
- 已处于目标或更后状态，正常 no-op。
- 任何状态更新都检查 CAS 影响行数；并发失败后重新读取再分类。
- 不要求用 Broker 全局顺序解决业务正确性。

---

## 四、逐服务 Consumer 改造

### 4.1 Order

完整执行根目录 `Order-Service-MQ完整更新Coding文档.md`：

- 真 Outbox。
- 删除 `MqConsumeGuard` 运行时使用。
- 所有 CAS 检查结果。
- 首次状态变化才产生副作用。
- 履约和退款单调投影。
- TeamSucceeded/TeamClosed 逐项隔离。
- `order.delay.command.topic` 改 `order.command.topic`。

如果 Order 文档已经单独执行，本阶段只按验收清单核对，不重复创建第二套 Outbox。

### 4.2 Inventory

当前三个 Consumer 继续使用 `OrderInventory` 作为幂等主权记录：

- ConfirmInventory：只有 `LOCKED -> CONFIRMED` 首次成功才扣减锁定量并确认售出；已确认 no-op。
- ReleaseInventory：只有可释放状态首次成功才回退库存/活动额度；已释放 no-op。
- RefundInventory：以 `refundId` 幂等，只有首次退款回库；已退款 no-op。
- 所有状态变化检查 CAS 结果，库存、活动额度和 OrderInventory 在同一个本地事务。
- Refund/Release 早于所需状态时抛异常重试，不静默 ACK。
- 消费 payload 只信任 orderId/refundId，本地查 OrderInventory；删除未使用的 sku/activity/quantity 或明确仅用于校验，不能据其直接改库存。
- 不新增 `mq_consume_log`。

测试：三种命令重复、Confirm/Release 并发、Refund 早于 Confirm 后重试、事务回滚库存恒等式不变。

### 4.3 GroupBuy 命令

重点修复：

1. `MarkGroupMemberPaid` 不能重复增加 `paid_count`。
   - TeamMember 必须由允许状态 CAS 到 PAID/GROUPING。
   - 只有成员 CAS 影响 1 行时才能 `paid_count + 1`。
   - 成员已经支付时 no-op。
   - 团队成团事件只在团队首次 CAS 到 SUCCESS 时进入 Outbox。
2. `CancelGroupMember` 必须真正释放团位。
   - 成员首次取消、team lockedCount 回退、排名/统计重建和 TeamMemberReleased Outbox 处于同一业务语义。
   - 已取消 no-op，不能重复释放 seat。
3. `RefundGroupMember`：
   - refundId/成员状态幂等。
   - 成功团退款不把团队 SUCCESS 回滚。
   - 若维护 refundCount，必须 CAS 后持久化，不能只改内存聚合。
4. `CloseExpiredTeam`：
   - 只有 FORMING 且 `now >= expectedExpireAt` 才关闭。
   - 首次关闭才产生 TeamClosed Outbox。
   - 延时消息和 DB 扫描竞争时只有一个 CAS 胜者发布。

不新增通用消费日志。

### 4.4 GroupBuy 投影

当前五个 TeamRanking Consumer 仅写日志，而排名在 Domain 中同步维护：

- 删除五个无业务效果的 TeamRanking Listener 和 Handler 入口。
- `asyncapi` 的 consumer 清单不再把它们算作真实消费者。

ActivityStats 不再用不幂等的 Redis `+1/-1`：

- 五种团队 Event 收到后都只调用 `rebuildActivityStats(activityId)`。
- Handler 从 GroupBuy 本地数据库查询当前团队/成员绝对统计，并覆盖 Redis 快照。
- 同一事件重复执行、乱序执行结果一致。
- 如果某类投影完全不再需要，可删除，而不是保留空日志 Consumer。

### 4.5 Goods 销量

修复 `SalesProjectionService` 和 `ProductSalesMapper.xml`：

```text
INSERT product_sales_event_log(order_id, message_type) 唯一键
  影响行数=0 → 重复，直接返回
  影响行数=1 → SQL 原子增加统计和 projection_version
  → 查询新的绝对值
  → 同事务插入 ProductSalesChanged Outbox
```

要求：

- 禁止 `exists` 后再 `INSERT IGNORE` 且不看影响行数。
- 禁止读旧值、Java 计算、覆盖写导致并发丢增量。
- Event Log、销量统计和 Outbox 在一个事务。
- `OrderRefunded` 以 `refundId+orderId` 幂等。
- 必填字段为空时抛异常，不静默 ACK。
- Goods 的 ProductChanged 和 ProductSalesChanged producer 全部切 Outbox。

### 4.6 Search

- ProductChanged 继续调用 Goods 获取最新绝对快照，重复重建幂等。
- ProductSalesChanged 使用 Elasticsearch 原子条件更新：仅 `incoming projectionVersion > current` 时更新销量字段。
- ProductChanged 重建时从 Goods 快照带回当前销量版本；结构字段更新不能用较旧销量覆盖较新版本。
- `SPU_DELETED` 删除与并发销量消息的规则明确：商品已删除时销量消息 no-op，不重建幽灵文档。
- 不新增消费日志，不生产 MQ。

测试：版本 12/13 并发、13 先写后 12 到达、结构重建和销量更新并发、删除后旧销量消息。

### 4.7 Marketing

修复 UserCoupon 的业务幂等和 CAS：

- Repository 更新使用 `WHERE user_coupon_id=? AND version=?`，成功后 version+1；影响 0 行重新读取并分类。
- UseCoupon 必须验证 `lockOrderId == orderId`；已经由同订单 USED 为 no-op，不同订单拒绝。
- ReleaseCoupon 必须验证订单归属；AVAILABLE/EXPIRED 为 no-op。
- RestoreCoupon 以 `restoreRefundId` 幂等，并建立适合当前模型的唯一约束/唯一操作记录，避免重复补券。
- Restore 可能早于 Use：退款完成事实到达时，即使券仍为 LOCKED，也要记录该 order 已终止并完成恢复语义；随后晚到的 UseCoupon 看到同订单已 restore 时 no-op，不能重新核销。
- 过期券需要补发时，补发记录以 refundId 唯一；并发重复只能创建一张补偿券。
- 不新增通用消费日志。

### 4.8 Fulfillment

- 数据库增加 `UNIQUE(order_id)`，CreateFulfillment 使用唯一约束完成幂等，不能只“先查再插”。
- Create 重复返回已有记录/no-op。
- Receive 在 ARRIVED→RECEIVED 首次变化时成功，已经 RECEIVED no-op。
- Refund 以 refundId/orderId 幂等；已经 REFUNDED no-op。
- Receive/Refund 早于 Create 时抛异常重试。
- Ship/Arrive 状态首次变化才产生对应 Event Outbox。
- Ship/Arrive 重复不能重复发布事件。

### 4.9 Refund

- `CreateSystemRefund` 真正使用 requestId；数据库增加唯一约束，重复命令返回同一退款单。
- 普通退款也保留 refundNo 唯一。
- RefundApplied/Approved/Rejected 只在首次状态变化时写 Event Outbox。
- RefundPayment Command 与审批状态在同一个本地事务写 Outbox。
- `PaymentRefunded` 重复到达时，只有首次把退款单推进 SUCCESS 才发布 RefundSucceeded。
- RefundSucceeded payload 补齐 refundAmount/refundedAt。
- 必填 refundNo/orderId 缺失时抛异常，不静默 ACK。

### 4.10 Payment

- RefundPayment 以 refundNo 为本地和支付宝接口共同幂等键。
- 外部调用前后的状态必须允许进程崩溃后查询/重试，不得生成新 refundNo。
- PaymentSucceeded 只在支付单首次 CAS 到 SUCCESS 时进入 Outbox。
- PaymentRefunded 只在退款首次确认成功时进入 Outbox。
- 两个 Event 补齐金额、渠道和毫秒时间字段。
- 不新增通用消费日志。

---

## 五、逐生产服务 Outbox 切换要求

### 5.1 Order

以专门 Order 文档为准。

### 5.2 Goods

改造当前 `RocketMqDomainEventPublisher`：

- `publish(topic,event)` 旧无 Tag 入口删除或禁止跨服务使用。
- `publish(topic,tag,event)` 只插 Outbox。
- 12 处 ProductChanged 发送点全部在对应商品事务内插 Outbox。
- SalesProjection 的 ProductSalesChanged 与销量投影一起提交。

ProductChanged 不设置 dedupKey，因为同一 SPU 可以连续发生多次合法配置变化；Search 重建最新快照天然合并。

### 5.3 GroupBuy

- 当前 Event/延时 Command publisher 改 Outbox。
- TeamOpened/Joined/Released/Succeeded/Closed 只有首次业务变化才发布。
- CloseExpiredTeam 使用绝对 deliverAt。
- 领域 Event 类可以暂时作为本服务 producer payload，但不得包含聚合、PO、任意 Object；字段必须与 Schema 一致。本次不为包名形式主义做无业务价值的大搬家。

### 5.4 Payment

- 支付回调本地事务第一次 CAS SUCCESS 时插 PaymentSucceeded Outbox。
- 退款确认本地事务第一次完成时插 PaymentRefunded Outbox。
- 禁止回调事务里直接发 MQ。

### 5.5 Refund

- Apply/Approve/Reject/Success Event 和 RefundPayment Command 全部 Outbox。
- 一个审批事务既改退款状态又产生 RefundApproved/RefundPayment 多条消息时，全部 Outbox 一起提交。
- 不因为“一个事务多消息”退回 RocketMQ 事务消息。

### 5.6 Fulfillment

- Ship/Arrive 事务中插对应 Event Outbox。
- 发送失败不能回滚已经由 afterCommit 提交的履约业务；PENDING 由扫描补发。

---

## 六、contracts/mq 简化与真实约束

### 6.1 目标目录

```text
contracts/mq/
├─ asyncapi.yaml              # 唯一 Topic/messageType/生产消费注册表
├─ schema/{owner}/*.json      # 33 个裸 payload Schema，每个 Schema 内嵌一个 examples
├─ check.py                   # 静态拓扑/命名/文件检查
└─ README.md                  # 人话规则和执行命令
```

删除或停止维护：

- `schema/common/message-envelope-v1.json`
- 66 个独立 valid/invalid example 文件；合法 example 合并进对应 Schema 的 `examples`
- 只用于批量生成上述重复文件的 `generate.py`
- 运行时不存在却在文档里强制的 Envelope 规则

如果保留独立 example 能明显服务测试，也允许保留“一条合法 example/消息”；但禁止同时维护 Envelope example、payload example、合法/非法重复副本而没有真实代码消费它们。

### 6.2 Schema 内容

每个 payload Schema 除字段外增加少量说明：

```text
x-producer
x-consumers
x-business-key
x-idempotency
x-time-unit = epoch-millis
examples
```

不要生成 Java 类。Schema 是语言无关共识，Java 类仍由双方本地维护。

### 6.3 check.py 的职责边界

静态脚本只负责：

- 33 个 messageType 全部登记且 Tag 同名。
- 每个 Event 有 producer 和至少一个 consumer；每个 Command 有唯一 handler。
- Listener 精确 Tag。
- 没有 `RocketMQListener<Object/Map>`。
- 没有旧 Topic、无 Tag 发送、RPC DTO/聚合/PO 直接上 MQ。
- `order.delay.command.topic` 不再出现。

脚本必须在输出中明确：静态检查不证明 producer/consumer JSON 字段兼容。

### 6.4 真实 Java 契约测试

每种消息至少具备：

1. producer 本地类型序列化测试，断言所有 Schema required 字段存在、类型和时间单位正确；
2. consumer 使用 Schema 内 example 反序列化成本地 Message，断言关键值；
3. producer 产生的 JSON fixture 能被所有 consumer 本地类型读取；
4. 缺少必填主键时 Consumer 必须失败，不能静默 ACK。

不需要为了测试创建共享 Java 类型。可以由根契约测试读取 fixture，也可以由双方模块分别读取同一 `contracts/mq/schema` 资源。

---

## 七、消息字段必须修复的已知偏差

至少逐项修复并增加测试：

| 消息 | 当前偏差 | 目标 |
|---|---|---|
| PaymentSucceeded | producer 缺 paidAmount/channel/paidAt | 全部发送，paidAt 毫秒 |
| PaymentRefunded | producer 缺 refundAmount/refundedAt | 全部发送 |
| RefundSucceeded | producer 缺 refundAmount | 补齐金额和 refundedAt |
| RefundPayment | Schema 有 refundAmount，部分本地类缺失 | 统一为整单实际退款金额 |
| Refund 四 Event | refundId 在 Long/String 间漂移 | refundId=DB Long，refundNo=业务 String |
| FulfillmentShipped | producer 为 occurredAt，Schema 为 shippedAt | 统一 shippedAt |
| FulfillmentArrived | producer 为 occurredAt，Schema 为 arrivedAt | 统一 arrivedAt |
| TeamOpened | producer 缺 lockedCount/expireAt | 补齐真实值 |
| TeamJoined | producer 缺 teamMemberId/userId/lockedCount | 补齐真实值 |
| 全部 BaseEvent/Command | 秒和毫秒混用 | MQ 一律毫秒 |
| CancelUnpaidOrder | expectedStatus/deadlineAt 未使用 | Consumer 真正校验 |
| Inventory Commands | 多余 sku/activity/quantity 未使用 | 收口到本地权威 orderId/refundId |

不得依赖 Jackson 自动把 Long 转 String 来掩盖契约错误。

---

## 八、阶段实施计划

### M0：基线与清单

- 保存全仓测试和 `check.py` 结果。
- 用代码重新生成 producer/consumer/topic/tag 清单，与本文 33 条核对。
- 记录当前六个数据库的 SQL 执行方式。

验收：没有未登记的实际消息，也没有只有文档没有代码的“幽灵消息”。

### M1：contracts 收口

- 移除运行时 Envelope 假设。
- `order.command.topic` 替换 delay Topic。
- 修正 33 个 payload Schema、字段类型和毫秒单位。
- 简化目录和 `check.py`。
- 先让静态检查通过。

### M2：Order 参考实现

- 完整执行 Order 专项文档 O1~O6。
- 通过 Order 测试后，才把同构 Outbox 推广到其他生产服务。

### M3：其他 producer Outbox

按顺序：goods → groupbuy → payment → refund → fulfillment。

每个服务都执行：

1. 建表和基础设施测试；
2. 切一个最小 producer；
3. 验证事务提交/回滚/补发；
4. 再切剩余发送点；
5. 扫描确认业务事务内没有直接 MQ send。

### M4：核心业务 Consumer 幂等

按风险顺序：

1. GroupBuy MarkGroupMemberPaid/Cancel/Refund；
2. Goods 销量；
3. Refund 系统退款和 PaymentRefunded；
4. Fulfillment 创建唯一约束与状态幂等；
5. Marketing 券 CAS/退款恢复；
6. Inventory 状态并发；
7. Payment 退款命令。

### M5：投影与乱序

- Order 履约/退款单调状态。
- Search ES 原子 version。
- GroupBuy ActivityStats 绝对值重建。
- 删除无效 TeamRanking Consumer。
- 批量 TeamSucceeded/TeamClosed 逐项隔离。

### M6：真实契约测试

- 33 条 producer 序列化和 consumer 反序列化测试。
- 修复已知字段偏差。
- `check.py` 与 Java 测试全部通过。

### M7：全量验证

执行：

```bash
python contracts/mq/check.py
mvn test
```

在有 RocketMQ/MySQL/Redis/Elasticsearch 环境时，补充一次真实冒烟；没有环境时不得伪造结果，记录哪些验证使用了 mock/fixture。

---

## 九、必须验证的端到端场景

### 9.1 生产可靠性

- 每个生产服务：业务提交+Outbox 提交。
- 每个生产服务：业务回滚+Outbox 回滚。
- 一个事务三到五条 Outbox 全部存在或全部不存在。
- Broker 暂停后业务可提交，Outbox 保持 PENDING；Broker 恢复后补发。
- afterCommit 后进程中断，扫描仍可发送。
- afterCommit 和扫描重复发送，业务结果不重复。

### 9.2 普通订单

```text
创建 → PaymentSucceeded
→ ConfirmInventory/CreateFulfillment/OrderReadyToShip/UseCoupon
→ Ship → Arrive → Receive
```

每个消息重复两次，最终状态和资源只变化一次。

### 9.3 拼团

- MarkGroupMemberPaid 重复不增加 paidCount。
- TeamSucceeded 在 PaymentSucceeded 前到达时先失败重试，前序完成后成功。
- TeamSucceeded 批量中一个订单异常，不阻断后续订单。
- CloseExpiredTeam 延时消息和扫描任务并发，只关闭一次、只发一条 TeamClosed。
- TeamClosed 的取消/退款列表重复不重复释放和退款。

### 9.4 退款

```text
RefundApplied → Approved → RefundPayment
→ PaymentRefunded → RefundSucceeded
→ Order REFUNDED
→ 库存/团/履约/券/销量回退
```

- Applied/Approved/Succeeded 乱序时 Order 单调到最终状态。
- PaymentRefunded 重复只产生一次 RefundSucceeded。
- RefundSucceeded 重复只产生一组下游 Outbox。

### 9.5 商品与搜索

- 同一销售消息并发重复只累计一次。
- 不同订单并发销量不丢增量。
- ProductSalesChanged 版本乱序只保留更大版本。
- ProductChanged rebuild 不覆盖更高销量版本。

### 9.6 券

- Use/Release/Restore 每种重复均幂等。
- Restore 早于 Use，最终券仍然是恢复态，晚到 Use 不重新核销。
- 过期券重复退款只补一张券。

---

## 十、最终验收清单

### 拓扑与契约

- [ ] 13 Topic、33 messageType 与本文一致。
- [ ] `order.delay.command.topic` 已替换为 `order.command.topic`。
- [ ] 所有 Listener 精确 Tag，无 Object/Map Listener。
- [ ] Body 为裸 payload，没有强制 Envelope。
- [ ] producer/consumer 本地类型字段、类型、单位一致。
- [ ] 时间全部 epoch 毫秒，金额全部分。
- [ ] contracts 目录已简化且真实 Java 契约测试可发现缺字段。

### 生产端

- [ ] order/goods/groupbuy/payment/refund/fulfillment 均有本地 Outbox。
- [ ] 所有 Outbox 与业务数据同事务。
- [ ] 所有业务事务中无直接 MQ send。
- [ ] afterCommit 立即发送，扫描补发。
- [ ] 同一逻辑消息重试使用稳定 messageId。
- [ ] 未使用 RocketMQ 事务消息。

### 消费端

- [ ] Order 当前 MqConsumeGuard 不再使用。
- [ ] 没有全服务复制消费日志状态机。
- [ ] Consumer 不吞异常、不静默丢必填字段错误。
- [ ] GroupBuy paidCount、seat、refund 幂等正确。
- [ ] Goods 销量事件插入和原子增量正确。
- [ ] Search ES version 原子更新。
- [ ] Marketing 使用 version CAS，Restore 乱序正确。
- [ ] Fulfillment orderId 唯一，Refund requestId 唯一。
- [ ] Inventory/Payment 状态和外部幂等键正确。
- [ ] 批量团队事件不会跳过后续订单。

### 范围控制

- [ ] 未新增 MQ 管理后台。
- [ ] 未新增自动 DLQ 重放平台。
- [ ] 未新增复杂告警/监控系统。
- [ ] 未新增共享消息 Java 包或跨服务消息类依赖。
- [ ] 未顺带重构与 MQ 无关的 v2.1 业务。

### 验证

- [ ] `python contracts/mq/check.py` 通过。
- [ ] 六个生产服务 Outbox 测试通过。
- [ ] 关键重复、乱序、并发、回滚场景通过。
- [ ] 根 `mvn test` 通过或已记录真实外部环境阻塞证据。

---

## 十一、Coding AI 执行记录

| 阶段 | 状态 | 实际改动 | 测试命令与结果 | 偏差/待办 |
|---|---|---|---|---|
| M0 基线 | PENDING |  |  |  |
| M1 contracts | PENDING |  |  |  |
| M2 Order | PENDING |  |  |  |
| M3 全 producer Outbox | PENDING |  |  |  |
| M4 核心 Consumer | PENDING |  |  |  |
| M5 投影/乱序 | PENDING |  |  |  |
| M6 契约测试 | PENDING |  |  |  |
| M7 全量验证 | PENDING |  |  |  |

若代码事实与本文冲突，必须先记录具体文件、现状和裁决，再修改本文执行记录；不得静默改回 RocketMQ 事务消息、统一 Envelope、全量 mq_consume_log 或复杂运维平台。
