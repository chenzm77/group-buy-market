# DeepSeek v2.1 TCC 实现审查与全面修改意见

> 审查对象：当前工作区中 DeepSeek 按《创建订单链路TCC全量更新Coding文档.md》分阶段完成的未提交代码。
>
> 审查基准：已经达成共识的创建订单 TCC 设计、项目现有 DDD 分层规范、MQ 契约规范，以及代码、SQL、Mapper、测试的真实行为。

## 1. 结论先说

这版代码不能直接进入人工业务验收，更不能部署。

问题不是设计方向错了。下列大方向基本正确：

- requestId 作为外部请求幂等键，Order 提前分配稳定 orderId。
- Order 使用创建流程表记录 TRYING / COMMITTED / ABORTED、租约和决定期限。
- Inventory、Marketing、Groupbuy 以 orderId 建立本地参与记录和状态机。
- Try 使用同步 RPC，Confirm / Cancel 使用 Order Outbox 异步广播创建决定。
- 一个订单限制在一个 SPU 内，允许多个 SKU。
- Order 仍由一个对外的 `OrderApplicationService` 承接用例，TCC 协作类放在 `app.process`。

真正的问题是：DeepSeek 分多轮执行后，完成了不少“类、表、接口和契约的外形”，却没有把同一条业务不变量贯穿到数据库、事务、消费者和旧链路清理中。当前存在多处代码可编译、单元测试可通过，但真实请求必然失败或产生不一致的硬错误。

综合判断：

| 维度 | 判断 |
|---|---|
| 总体设计方向 | 正确，可保留 |
| Order 流程骨架 | 可保留，但有关键事务和 ID 错误 |
| Inventory | 状态模型可保留，应用与持久化必须修正 |
| Marketing | 状态模型可保留，UserCoupon CAS 基本需要重写 |
| Groupbuy | 新旧两套路径混杂，建议按本设计重新完成整个阶段 |
| MQ 契约文件 | 外形基本建立，运行时消息与版本并未真正对齐 |
| DDD 分层 | Order 基本符合共识；Groupbuy 明显回退 |
| 测试可信度 | 不足以证明主链路可用 |

建议不要推翻 TCC 总设计，也不要在当前代码上无序打补丁。应按本文第 10 节的顺序逐服务修复，每个阶段用真实数据库集成测试封口。

---

## 2. 审查范围和真实执行状态

当前工作区共有 192 个状态变化项：83 个已跟踪文件被修改、14 个已跟踪文件被删除、95 个未跟踪项。改动横跨 Order、Inventory、Marketing、Groupbuy、Goods 和 MQ 契约。

全仓执行结果：

- Maven 全仓测试：`BUILD SUCCESS`。
- MQ 静态检查：35 个 messageType，检查通过。
- Maven 同时提示 Marketing Infrastructure 重复声明 Dubbo 依赖。

但是 Coding 文档末尾的执行记录自相矛盾：

- M3 一行同时写着 `DONE` 和“待完成仓储、编排、消费者、对账”。
- M4 写 `DONE(核心)`，同时承认 Groupbuy Outbox、真实投影、orderId 生命周期都没做。
- M6 写 `PENDING`，M8 又写全量 `DONE`。
- 最后的说明又称 M4-M6/M8 未实施。

因此，不能把执行记录或 `BUILD SUCCESS` 当作完成证明，本次审查只相信实际代码和可复现行为。

---

## 3. P0：必须先修的阻断问题

以下任何一项未修，都不应开始端到端业务验收。

### P0-1：预分配 orderId 没有写进真实订单，系统会出现两个 orderId

期望不变量：

```text
t_order_id_alloc.order_id
= t_order_create_process.order_id
= t_order.id
= 三个参与者的 order_id
= MQ 中的 orderId
```

实际实现：

- `OrderCreationTxSupport.commitOrder` 先把预分配 ID 填进聚合根，然后调用 `orderRepository.save(order)`。
- `OrderRepositoryImpl.save` 把对象插入后，又用数据库生成键覆盖聚合根 ID。
- `OrderMapper.xml` 的 INSERT 根本没有插入 `id` 列，并配置了 `useGeneratedKeys="true"`。

结果是：流程表和三个参与者持有预分配 orderId，而 `t_order` 持有另一个自增 ID。接口返回的 orderId 找不到订单，后续支付、取消、库存、券、团位和销量消息全部会断。

修改要求：

1. 新链路 INSERT 必须显式写入 `t_order.id`。
2. 新链路不得使用数据库再次生成订单主键。
3. Repository 不得覆盖已经存在的领域 ID。
4. 若旧入口仍需要自增主键，必须拆成明确的 legacy insert，不能由同一个 `save` 猜测。
5. 加真实 MySQL 集成测试，断言上面五处 ID 完全相同。

证据位置：

- `group-buy-market-order/.../OrderCreationTxSupport.java:78-87`
- `group-buy-market-order/.../OrderRepositoryImpl.java:28-34`
- `group-buy-market-order/.../OrderMapper.xml:24-31`

### P0-2：Inventory 总表生成 ID 没有回填，库存明细外键为 null

`OrderInventoryRepositoryImpl.save` 把临时 PO 交给 MyBatis 后直接丢弃，没有将生成的 `id` 写回 `OrderInventory`。随后应用服务使用 `oi.getId()` 创建 `t_order_inventory_item.order_inventory_id`。

真实数据库中该列为 NOT NULL，因此首次多 SKU Try 会在插明细时失败；如果数据库被放宽，则会产生孤儿明细。

修改要求：Repository 保留传入 MyBatis 的 PO，插入后把生成 ID 回填聚合根，或者让 Repository 返回持久化后的聚合根。为“总表 + 两条 SKU 明细 + 库存和活动额度一起提交/回滚”增加真实数据库事务测试。

证据位置：

- `group-buy-market-inventory/.../OrderInventoryRepositoryImpl.java:42-44`
- `group-buy-market-inventory/.../InventoryApplicationService.java:234-239`

### P0-3：Marketing 的首次券 Try 在 SQL 层必然失败

应用读取一张 AVAILABLE 券，然后调用 `reserveByOrderIdCas`。SQL 在 SET 中把 `reservation_order_id` 设为当前订单，但 WHERE 同时要求旧值已经等于当前订单。

新券的旧值应为 null，因此首次 Try 影响行数一定是 0，并被解释为券冲突。

正确 SQL 应区分：

- 首次占用：`AVAILABLE + reservation_order_id IS NULL + version` → `RESERVING + orderId`。
- 同订单重试：通过 `OrderCoupon(orderId)` 返回稳定结果，不重复抢券。
- 其他订单持有：明确冲突。

证据位置：

- `group-buy-market-marketing/.../UserCouponRepositoryImpl.java:30-32`
- `group-buy-market-marketing/.../MarketingMapper.xml:49-57`

### P0-4：Groupbuy 的 Team、Member、Reservation 三个生成 ID 都没有正确落地

当前顺序是：

1. 先插 `GroupOrderReservation`，此时 teamId/memberId 都为空。
2. 再插 Team 和 Member。
3. 只在内存里给 Reservation 设置 teamId/memberId，不再 UPDATE 数据库。

同时三个 Repository 都把生成键写进临时 PO 后丢弃：

- Reservation 的 `id` 不回填。
- Team 的 `id` 不回填。
- TeamMember 的 `id` 不回填。

结果可能是 Member 因 teamId=null 直接插入失败；即使表约束允许，Reservation 仍永久缺少 teamId/memberId，Confirm 一定报“无拼团预留参与记录”。

修改要求：

- 开团：同一事务内先创建完整 Team 和 Member并拿到 ID，再插入完整 Reservation；或者在插 Reservation 后提供明确的 CAS 绑定接口。推荐前者，步骤更少。
- 参团：先对 Team 做带状态和版本的占位 CAS，再创建 Member，再保存完整 Reservation。
- 所有 Repository 必须把生成键回填。
- 任一步失败，本地事务必须把团队计数、Member 和 Reservation 一起回滚。

证据位置：

- `group-buy-market-groupbuy/.../GroupBuyApplicationService.java:152-200`
- `group-buy-market-groupbuy/.../GroupOrderReservationRepositoryImpl.java:31-33`
- `group-buy-market-groupbuy/.../TeamRepositoryImpl.java:48,82`

### P0-5：Groupbuy 的 SPU 迁移只停留在领域对象，持久化完全缺失

`GroupTeam` 新增了 spuId，但：

- `GroupTeamPO` 没有 spuId。
- Repository 的 PO/Entity 转换没有 spuId。
- Mapper resultMap 和 INSERT 没有 spu_id。
- Join Try 会比较 `team.getSpuId()`，而从数据库加载后它永远是 null，所以参团全部失败。

SQL 迁移还写错了表名：代码实际使用 `t_group_team`、`t_group_team_member`，迁移却 ALTER `group_team`、`team_member`。

修改要求：完整补齐 PO、Mapper、XML、Repository 映射和数据回填；迁移 SQL 使用真实表名，并在切流前检查历史 Team 的 spuId 是否可以从活动/商品数据确定性回填。

证据位置：

- `group-buy-market-groupbuy/.../TeamRepositoryImpl.java:105-125`
- `group-buy-market-groupbuy/.../TeamMapper.xml:5-30`
- `group-buy-market-groupbuy/docs/sql/v2.1/V216__groupbuy_order_tcc_and_outbox.sql:31-43`

### P0-6：Inventory 三条生命周期状态 CAS 永远使用错误的 expectedStatus

`markOrderSold`、`release`、`refund` 会先把内存聚合根状态改成目标状态，应用随后把 `oi.getStatus()` 当作数据库旧状态传给 CAS。

例如数据库是 ORDER_CONFIRMED，聚合执行 `markOrderSold()` 后变成 SOLD，最终 SQL 实际尝试 `SOLD -> SOLD`，影响行数为 0。卖出、释放、退款主路径都会失败并回滚。

修改要求：领域动作前保存 `fromStatus`，或者让领域动作返回 `StateTransition(from,to,changed)`；Repository 的 expectedStatus 必须是变更前状态。所有 CAS 影响行数都必须检查并重读分类。

证据位置：

- `InventoryApplicationService.java:321-340`
- `InventoryApplicationService.java:345-366`
- `InventoryApplicationService.java:371-406`

### P0-7：Marketing 的 Use / Release / Restore 重复了同一个 CAS 错误，并且忽略结果

三条路径同样先把 OrderCoupon 改成目标状态，再将 `oc.getStatus()` 作为 expectedStatus。更严重的是，返回的影响行数完全没有检查。

因此可能出现 UserCoupon 已被使用或恢复，而 OrderCoupon 仍停留在旧状态；事务仍会正常提交。

修改要求：保存 fromStatus；UserCoupon 与 OrderCoupon 每一个 CAS 都检查影响行数；0 行重读后只允许判定为“相同业务已完成”或“更后状态”，否则抛异常使整个本地事务回滚。

证据位置：

- `MarketingApplicationService.java:263-279`
- `MarketingApplicationService.java:281-297`
- `MarketingApplicationService.java:299-315`

### P0-8：UserCoupon 的生命周期状态矩阵不完整

当前 `releaseReservationCas` 只允许 `RESERVING -> AVAILABLE`。但创建 Confirm 后券已经是 LOCKED，订单取消时 ReleaseCoupon 无法释放它。

当前 Restore 只允许 `USED -> AVAILABLE`，没有按 orderId 校验归属，也无法安全处理 MQ 乱序时的 RESERVING/LOCKED。

修改要求：冻结一张明确状态矩阵：

| 命令 | 允许来源 | 目标 | 必须校验 |
|---|---|---|---|
| creation confirm | RESERVING | LOCKED | reservationOrderId=orderId |
| creation cancel | RESERVING | AVAILABLE/EXPIRED | reservationOrderId=orderId |
| use | RESERVING/LOCKED | USED | reservationOrderId=orderId |
| release | RESERVING/LOCKED | AVAILABLE/EXPIRED | reservationOrderId=orderId |
| restore | USED/RESERVING/LOCKED | AVAILABLE/EXPIRED | reservationOrderId=orderId、refundId 幂等 |

每条 SQL 必须带 version 和订单归属，不能只凭 userCouponId 修改。

### P0-9：Groupbuy 的 v2 生命周期生产者和消费者不是同一份协议

Order 发送的 v2 消息只含 orderId（退款另带 refundId/reason），这是已确定的设计：Groupbuy 必须用 orderId 查询本地 Reservation 得到 teamId/memberId。

但 Groupbuy 消费消息类仍带 teamId/teamMemberId，Consumer 又把这些 null 字段组装成旧 RPC DTO，最终调用旧的 `memberPaid(teamMemberId)`、`cancelMember(teamMemberId)`、`refundMember(teamMemberId)`。

后果：支付可能直接报成员不存在，取消和退款可能 no-op；团队计数和成员状态不会正确变化。

修改要求：新增并只保留 `markPaidByOrderId`、`cancelByOrderId`、`refundByOrderId` 三个 Application 用例；内部锁定 Reservation 和 Member，按状态 CAS；Consumer 只校验本地 v2 Message 后调用这些用例。不要再构造旧 RPC DTO。

证据位置：

- Order producer message：`group-buy-market-order/.../MarkGroupMemberPaidMessage.java:10-20`
- Groupbuy consumer message：`group-buy-market-groupbuy/.../MarkGroupMemberPaidMessage.java:10-25`
- `GroupMemberPaidConsumer.java:23-28`
- `CancelGroupMemberConsumer.java:23-28`
- `RefundGroupMemberConsumer.java:23-28`

### P0-10：Groupbuy 本地 Outbox 完全没有实现，仍在事务中直发旧领域事件

SQL 虽然创建了 `mq_outbox`，运行时代码却没有 Groupbuy Outbox Writer、Dispatcher、扫描 Job 或 Application Publisher。现有 `RocketMqDomainEventPublisher` 仍直接调用 `RocketMQTemplate.convertAndSend`。

这同时违反两条已达成共识：

- Team/Member/Reservation 本地事务与团队事件必须用 Outbox 保证双写一致性。
- 跨服务消息应该由 Application 发布本地 Integration Message，Domain 不直接控制 MQ。

修改要求：按 Order 已有机制实现 Groupbuy 自己的 Outbox，不共享 Java 包；Application 在本地状态事务内写 Outbox；删除新运行路径对 `RocketMqDomainEventPublisher` 的依赖。

证据位置：

- `group-buy-market-groupbuy/.../RocketMqDomainEventPublisher.java:14-35`
- Groupbuy SQL 只有表：`V216__groupbuy_order_tcc_and_outbox.sql:55-77`

### P0-11：Groupbuy 实际发送的团队事件不符合 v2 Schema

v2 Schema 使用 spuId，并规定多个必填字段；当前事件类仍使用 skuId，而且缺少字段：

- TeamOpened 缺 spuId、lockedCount、expireAt。
- TeamJoined 缺 teamMemberId、spuId、userId、lockedCount。
- TeamMemberReleased 使用 skuId。
- TeamSucceeded 使用 skuId。
- TeamClosed 使用 skuId。

`ActivityStatsProjectionHandler.onTeamOpened` 甚至直接把 `event.getSkuId()` 当作 spuId 初始化统计，必然污染活动统计。

修改要求：领域事件与跨服务 Integration Message 分开。由 Application 根据完整的 Team/Member 事实构造严格符合 v2 Schema 的本地 Message；统一毫秒时间；增加生产端和消费端真实序列化测试。

证据位置：

- `TeamCreatedEvent.java:14-27`
- `TeamJoinedEvent.java:14-25`
- `TeamSucceededEvent.java:18-30`
- `TeamClosedEvent.java:19-34`
- `ActivityStatsProjectionHandler.java:25-28`

### P0-12：临时团 Confirm 后没有设置过期时间，也没有公开事件

开团 Try 先调用 `team.open()`，随后主动把 expireTime 改成 null。Confirm 只把 WAIT_LEADER_ORDER 改成 FORMING，没有恢复 expireTime，也没有在同一事务写 TeamOpened 和 CloseExpiredTeam Outbox。

结果是团虽然 Confirm，却不会被公开投影，也永远不会被 `expire_time < now` 的超时任务选中。

修改要求：Confirm 首次成功时同时完成：

1. Team WAIT_LEADER_ORDER → FORMING。
2. 根据 Reservation.expireSeconds 写入明确 expireTime。
3. Member PENDING_ORDER → WAIT_PAY。
4. Reservation TRIED → CONFIRMED。
5. 写 TeamOpened 事件 Outbox。
6. 写 CloseExpiredTeam 延时命令 Outbox。

六项必须处于同一个本地事务，并以首次状态 CAS 作为副作用开关。

---

## 4. P1：重要可靠性和协议问题

### P1-1：Order 恢复任务的 `@Transactional` 实际没有生效

`recover()` 在同一个对象内部调用 `recoverOne()`。Spring 基于代理的事务不会拦截这种 self-invocation，因此 `TRYING -> ABORTED` 和 Aborted Outbox 不是同一事务。

可能出现流程已经 ABORTED，但消息未落 Outbox，三个参与者永远等不到 Cancel。

修改要求：把逐条恢复事务放进 `OrderCreationTxSupport.abortByRecovery`，Job 只负责扫描和逐条调用；或者显式使用 TransactionTemplate。不要在 Job 同类方法上依赖自调用事务。

证据：`OrderCreationRecoveryJob.java:36-68`。

### P1-2：Order 查询不会加载 OrderItem，销量会静默写成 0

OrderItem Repository 已实现查询，但 OrderRepository 和 DomainService 从未加载 items。新订单又不再填写旧 `quantity` 列。

因此支付/成团进入 WAIT_SHIP 或退款时，`totalQuantity()` 会回退为 0；Goods 只检查非 null，会把 0 当作有效销量事实。

修改要求：按 Coding 文档要求，在 Order 聚合读取边界一次性加载 header + items，所有 query/lifecycle 都拿完整聚合；Goods 同时校验 `totalQuantity > 0`，防止上游错误静默污染读模型。

证据位置：

- `OrderDomainServiceImpl.java:77-83`
- `OrderRepositoryImpl.java:46-60`
- `OrderItemRepositoryImpl.java:40-50`
- `OrderApplicationService.java:357-366`
- `SalesProjectionService.java:33-46`

### P1-3：硬决定期限没有约束前台接管和续租

当前接管 SQL 只判断 lease 过期，不判断 decision_deadline；续租也不判断或截断到 deadline。只要恢复 Job 尚未来得及跑，前台重试就能在硬期限后重新接管、续租并提交。

修改要求：

- 前台进入 TRYING 时先检查 decisionDeadline。
- acquire/renew SQL 都带 `decision_deadline > now`。
- 新 leaseUntil 不得超过 decisionDeadline。
- 到期后只允许恢复事务决定 ABORTED，不能再发起 Try。

证据：`OrderCreationProcessMapper.xml:69-80`。

### P1-4：续租和进度 CAS 的影响行数被忽略

Try 返回后调用 `markProgress/renewLease`，但完全不判断是否更新成功。执行者即使已经丢失 ownerToken，也会继续调用后续写 RPC，直到最后 Commit 才发现租约丢失。

修改要求：每次远程调用前续租，返回后更新进度；任何一次影响行数不是 1 就立即停止，不得再发下一个 Try。

### P1-5：COMMITTED 重试只相信流程表，不验证真实订单

`finishCommitted` 直接从 Process 拼一个 CREATED 响应，不读取 `t_order`：

- 掩盖了 P0-1 的“流程已提交但订单 ID 不存在”。
- 订单后来已经支付/取消，重试仍返回 CREATED。

修改要求：COMMITTED 必须读取稳定订单；找不到订单视为系统不变量破坏并告警，不能伪造成功。创建接口的响应状态语义也要冻结：返回“创建决定成功”还是当前订单状态，二者选一个并统一。

证据：`OrderCreationTccProcess.java:210-215`。

### P1-6：业务失败靠字符串白名单分类

当前只 catch `AppException`，再用硬编码 code 字符串判断业务失败。Dubbo 包装异常、数据库异常、运行时异常不会进入统一的技术失败处理；服务新增错误码也容易被误判。

修改要求：ACL 层把下游结果翻译成明确的本地 `ParticipantBusinessException` / `ParticipantTechnicalException`，编排器按类型决定 ABORT 或保留 TRYING。禁止解析异常消息或在流程里维护跨服务字符串清单。

### P1-7：写 RPC 超时和重试配置没有落实

配置项 `participant-rpc-timeout-ms` 没有被使用。Order 的三个 `@DubboReference` 也没有 Coding 文档规定的 `timeout=3000,retries=1`。相反，三个参与者查询 Order 决策的只读 RPC 已配置 retries=2，这是正确的。

修改要求：在三个写 RPC Reference 上显式配置并增加测试/启动期检查，删除无效配置字段或真正绑定它。

### P1-8：数据库 orderId 分配器对 affectedRows 的假设不可靠

`INSERT ... ON DUPLICATE KEY UPDATE order_id=LAST_INSERT_ID(order_id)` 在重复键场景的 affectedRows 会受 MySQL/驱动配置影响，可能是 0 或 2；代码却强制要求等于 1。

修改要求：执行语句后在同一事务、同一连接读取 `LAST_INSERT_ID()`，只验证返回 ID 非空且大于 0；用真实 MySQL 测首次、重复和并发，而不是 Mockito。

### P1-9：Process 的 saveIfAbsent 和多个参与者把所有异常都当重复键

例如 `OrderCreationProcessRepositoryImpl.saveIfAbsent` catch `Exception` 后直接返回 false。数据库断连、字段错误、表不存在都会被伪装成并发幂等命中。Inventory、Marketing、Groupbuy 的部分墓碑/首次写入也存在相同写法。

修改要求：只捕获 `DuplicateKeyException`；其他异常原样抛出，交给事务和技术失败策略。

### P1-10：拼团计价允许活动中不存在的 SKU 按原价下拼团订单

多 SKU 计价中，如果 activity 有效但某个 SKU 没有 activityItemPrice，代码会回退到原价。这样用户可以把未配置到活动的 SKU 放进拼团订单。

修改要求：GROUP_BUY 下每个 SKU 都必须存在活动明细和活动价；所有 SKU 的 activity、SPU 和 groupSize 必须一致。任一个不满足，在任何 Try 前确定性失败。

证据：`OrderPricingPolicy.java:143-170`。

### P1-11：Inventory 空回滚墓碑构造会抛异常

无记录 Cancel 时创建一个只有 orderId 的对象，随后调用 `markCreationCancelled`；但该领域方法只允许 RESERVED → CREATION_CANCELLED，null 状态会直接报错。

修改要求：提供语义明确的 `createCancelledTombstone(orderId, reason)` 工厂，不要用正常状态迁移方法伪造墓碑。

证据：

- `InventoryApplicationService.java:277-295`
- `OrderInventory.java:76-87`

### P1-12：Inventory 活动额度 CAS 结果被忽略

卖出、释放和退款路径检查了 Stock 的影响行数，却不检查 ActivityQuota。可能库存成功变更、额度没有变，订单库存状态仍被提交。

修改要求：每一项 Stock 和 Quota CAS 都必须恰好更新 1 行，否则整个本地事务回滚。

### P1-13：参与者的“已有记录即幂等成功”状态判断过宽

Inventory Try 对同 fingerprint 的任何非 CREATION_CANCELLED 记录都返回成功，包括 RELEASED/REFUNDED。Marketing 和 Groupbuy 也有类似倾向。

修改要求：每个 Try 明确列出允许幂等成功的状态；资源已经被释放/退款属于协议冲突，不能重新声称 Try 成功。

### P1-14：Groupbuy 团队和成员计数缺少可靠幂等门

- `casOccupySeat` 只检查数量，不检查 Team 必须处于 FORMING、未过期和 version。
- `casMemberPaid` 每收到一次消息就加 paid_count，没有用 Member 首次状态 CAS 作为门；重复消息会重复加人。
- release/cancel/refund 同样没有完整的成员状态与团队计数联动。

修改要求：先 CAS Member 的业务状态，只有首次成功者才能改变 Team 计数；Team 更新同时带状态、version 和上下限。0 行必须重读判断重复、后继或冲突。

### P1-15：旧的 Groupbuy PENDING_ORDER 本地超时任务仍然存活

新共识是 Order 创建决定为唯一权威，参与者只能通过创建决定事件或查询 Order 决定对账，不能按本地年龄盲放。

`PendingOrderTimeoutScanJob` 和旧的 requestId cancel/bind 流程仍在运行。即便当前新 Member 没填 requestId 导致它大多不处理新数据，保留两套决策权本身就是隐患。

修改要求：停用并最终删除该 Job；只保留 `GroupOrderReservationReconciliationJob`。正常的 FORMING 团过期任务属于另一类业务，可以保留。

### P1-16：Groupbuy 排名投影仍是日志空壳，统计投影没有幂等

Coding 文档要求 MQ 成为公开读模型的唯一更新源，但当前 Ranking Handler 只打印日志，Domain 仍同步写 Redis。统计是增量更新，却没有使用已建的 `t_group_activity_projection_event` 做事件幂等，重复消息会重复累计。

修改要求：

- 删除 Domain 命令侧直接改排名的写路径。
- Ranking Handler 实际执行绝对 score ZADD/remove。
- ActivityStats 处理前插入业务事件幂等键；唯一键冲突直接 no-op。
- 事件处理和统计更新放同一数据库事务。

### P1-17：Outbox 的 schemaVersion 被永久写死为 1

Order Outbox Writer 无论发送 v1 还是 v2 消息，都保存 `schemaVersion=1`。当前大量生命周期消息已经升级到 v2，因此 Header 与 Body/Schema 不一致。

修改要求：Publisher 接口显式接收版本，或者维护一份 messageType→version 的本地不可变注册表。写 Outbox 时保存真实版本，并在 Dispatcher 测试中验证 Header。

证据：`OutboxWriter.java:49-64`。

### P1-18：MQ 静态检查没有验证它声称验证的核心内容

`check.py` 目前主要检查：文件名存在、Listener 有精确 Tag、Listener 不是 Object/Map。它没有真正：

- 用 JSON Schema 校验合法/非法样例。
- 比较 Java 消息字段和 Schema required/properties。
- 证明每条消息有正确生产者。
- 验证运行时 schemaVersion。
- 发现“Groupbuy 仍发送 skuId，而 Schema 要 spuId”。

所以“35 messageTypes 检查通过”只能证明目录和 Tag 外形存在，不能证明契约对齐。

修改要求：保留静态检查，但增加 Java round-trip + Schema 校验；至少对本次所有 v2 消息逐条覆盖 producer class、consumer class、合法样例和缺必填样例。

### P1-19：SQL 迁移把关键唯一约束留成注释

Inventory 的 `order_id UNIQUE`、Groupbuy Member 的 `order_id UNIQUE` 都只是注释。没有硬约束，就无法在并发下保证“一单一个参与记录”。

修改要求：迁移要拆成可执行的 expand/backfill/validate/constraint/cutover 阶段，关键唯一键在切新代码前必须真实存在；不能把人工提示当迁移完成。

---

## 5. P2：可读性、分层和清理问题

### P2-1：Order 新旧接口仍是双轨

`OrderCreationStrategy`、三个 ACL Provider 和三个参与者 API 中仍保留 requestId reserve/bind/compensate 方法。新编排不再需要它们，但它们仍是可调用的运行时入口。

建议：先用全仓引用审计确认没有客户端，再从接口、实现、DTO 和 RPC Trigger 一起删除；若必须灰度兼容，要显式加 Deprecated 和开关，不能让新代码误用。

### P2-2：Order 领域仍残留旧创建状态语义

Order 聚合和常量中仍能看到 CREATING / CREATE_FAILED 及旧 Saga 时代的创建方法。新的创建流程状态属于 Process，真实 Order 只在 Commit 时出现，不应再让 Order 聚合表达“半创建订单”。

建议：确认历史数据迁移后清理这些新路径不会使用的状态和方法；若为旧数据查询保留，只保留只读解释，不提供新写入口。

### P2-3：Order Strategy 校验方法被绕过

新 TCC 只调用 `tryReserveGroup`，没有调用 Strategy 的 `validate`。现在 Normalizer 覆盖了一部分输入校验，但 `groupSize` 等规则仍留在永远不会执行的方法里。

建议：保留策略模式，但让它只承接普通单/拼团单真实差异。校验应接收 NormalizedRequest + PriceQuote，并由流程在 Try 前显式调用；删除旧 reserve/bind/compensate 方法。

### P2-4：OrderPricingPolicy 同时保留单 SKU 和多 SKU 两套完整实现

旧 `quote/quoteWithCouponDiscount/resolveGoods/buildQuote` 与新 `quoteMultiSku` 并存，规则会逐渐漂移。这次已经出现活动明细缺失规则只在某一路被忽略。

建议：将单 SKU 也规范化成一项 items，统一走一个计价入口；保留兼容 DTO 转换，不保留两套规则实现。

### P2-5：Groupbuy 的 DDD 分层明显不符合项目共识

当前 DomainService：

- import API DTO。
- 直接依赖 DomainEventPublisher 控制跨服务消息。
- 直接写 TeamRankingRepository/ActivityStatsRepository 这类读模型。

这不是“Domain 不能调 Repository”的问题；而是领域规则、跨服务发布和读模型投影混在同一个服务中。

建议职责：

- Domain：Team/Member/Reservation 的状态规则和纯领域结果。
- Application：TCC 用例、事务、Outbox Integration Message、DTO 转换。
- Trigger：RPC/MQ 入参校验并调用 Application。
- Infrastructure：Repository、ACL、Outbox、Redis 投影实现。

### P2-6：GroupBuyApplicationService 充满全限定类名和并列旧入口

这部分是典型分段生成痕迹：同一个类上半部使用正常 import，下半部大量写全限定类名；旧 requestId 接口、旧 memberId 接口和新 orderId TCC 接口并排存在。

建议不要只做格式化。先按新协议删除/隔离旧入口，再把状态规则收回聚合根/领域服务，Application 保留可读的用例编排。

### P2-7：Marketing Infrastructure 重复声明 Dubbo 依赖

同一个 POM 第 9 行和第 15 行重复声明 `dubbo-spring-boot-starter`，Maven 已给出 warning。删除重复项。

### P2-8：两个 v1 Schema 的 `$id` 错写成 v2

文件名是 `OrderCreationCommitted-v1.json` / `OrderCreationAborted-v1.json`，内部 `$id` 却指向 v2。应修正，避免契约工具和文档解析产生错误版本标识。

### P2-9：`gen_tcc_v2.py` 是一次性生成痕迹

如果它是正式契约生成工具，需要补入口、输入、幂等性和验证说明；如果只是 DeepSeek 临时批量生成 Schema 的脚本，应从最终提交删除，避免成为无人维护的第二真相源。

---

## 6. 对 Order 现有结构的评价

Order 的结构方向不需要推翻：

```text
OrderApplicationService
  └─ OrderCreationTccProcess        长流程编排，不开大事务
       ├─ Normalizer / Pricing      Try 前确定性计算
       ├─ 三个 ACL Try              顺序同步写 RPC
       └─ OrderCreationTxSupport    getOrCreate / commit / abort 短事务

Infrastructure
  ├─ Process / Order / Item Repository
  ├─ participant ACL implementation
  └─ Outbox Writer / Dispatcher
```

这符合已经达成的 Application/Domain 分工：创建订单是跨服务用例，TCC 编排属于 Application；Order Domain 只维护订单上下文内部状态规则。

需要修的是实现细节和双轨残留，而不是再次把流程塞回 Domain，也不是再拆多个彼此依赖的 ApplicationService。

建议最后保留以下核心类：

- `OrderApplicationService`：唯一对外用例入口。
- `OrderCreationTccProcess`：长流程编排。
- `OrderCreationTxSupport`：三个短事务。
- `NormalizedOrderRequest`：请求规范化。
- `OrderCreationProcessState`：流程状态与租约规则。
- `OrderPricingPolicy`：唯一多 SKU 权威计价入口。
- `OrderCreationStrategy`：只表达普通/拼团真实差异。

---

## 7. 三个参与者应统一遵守的实现模板

不需要抽共享包，但三服务的语义必须一致。

### 7.1 Try 模板

```text
校验入参并规范化资源列表
→ 计算 fingerprint
→ SELECT branch BY orderId FOR UPDATE
→ 若 CANCELLED 墓碑：拒绝迟到 Try
→ 若允许的成功状态且 fingerprint 相同：幂等返回
→ 若其他状态或 fingerprint 不同：协议冲突
→ 无记录：本地事务内占资源 + 插完整 branch/detail
→ 返回稳定结果
```

### 7.2 Confirm 模板

```text
按 orderId 锁 branch
→ 无记录：协议异常，等待重试/对账，不凭空创建成功
→ 已 Confirm 或后继状态：幂等 no-op
→ 仅允许 Try 状态 CAS 到 Confirm
→ Confirm 引发的本地可见性/状态变化同事务完成
```

### 7.3 Cancel 模板

```text
按 orderId 锁 branch
→ 无记录：插 CANCELLED 墓碑（空回滚）
→ 已 CANCELLED：幂等 no-op
→ Try 状态：释放本地资源并 CAS CANCELLED
→ Confirm/后继状态：协议冲突，绝不回滚已提交业务
```

### 7.4 生命周期模板

```text
MQ 只携带 orderId（refund 另带 refundId）
→ 本地按 orderId 找 branch 和真实资源
→ 聚合根验证状态
→ 保存 fromStatus
→ 资源 CAS
→ branch CAS(fromStatus,targetStatus,version)
→ 每个影响行数必须验证
→ 首次 CAS 成功才触发团队计数/其他副作用
```

### 7.5 对账模板

参与者只扫描长期 Try 状态，然后查询 Order 创建决定：

- COMMITTED：调用本地 Confirm。
- ABORTED：调用本地 Cancel。
- TRYING：保留。
- found=false 或 RPC 失败：保留并告警，不盲放。

Order 是创建决定的唯一权威；参与者没有独立决定“这单失败了”的权力。

---

## 8. MQ 修正清单

### 8.1 本次 TCC 版本必须完成

- OrderCreationCommitted / Aborted：v1，Order Outbox 发送。
- Inventory、Marketing、Groupbuy：本地 Message 消费，只按 orderId 决策。
- Inventory/Marketing/Groupbuy 生命周期命令：v2、orderId-only。
- Groupbuy 团队公开事件：v2、spuId 语义。
- Order 生命周期与销量事件：v2、totalQuantity。
- Order Outbox 按 messageType 写真实 schemaVersion。
- Groupbuy 所有对外事件和延时命令走本地 Outbox。
- 所有消息 Body 保持裸 payload；messageId/schemaVersion/source/businessKey 留在 Header。
- 不创建共享 Java contracts 包。

### 8.2 全项目 Outbox 共识的剩余范围

当前全仓仍可找到 Payment、Fulfillment、Goods、Groupbuy、Refund 的 `RocketMQTemplate.convertAndSend` 直发实现。对最新 TCC Coding 文档而言，Groupbuy 是本次明确必须修的；Goods 被文档限定为兼容改动；另外三个服务属于此前“全服务 Outbox”共识尚未完成的系统债务。

不要在修 TCC P0 时顺便大规模改完全部服务。建议先让创建订单四服务闭环可靠，再单独按服务迁移剩余生产者到各自本地 Outbox。否则审核面会再次失控。

---

## 9. 为什么现在的测试全过仍然不可信

Coding 文档建议 19 个关键测试类，当前只精确存在其中 4 个：

- `OrderInventoryTccTest`
- `OrderCouponTccTest`
- `GroupOrderReservationTccTest`
- `MqContractRoundTripTest`

而且前三个主要测试纯聚合状态，没有覆盖应用服务与真实数据库。缺失的关键能力包括：

- requestId 并发绑定唯一 orderId。
- MySQL `LAST_INSERT_ID()` 首次/重复/并发。
- `t_order.id` 与 Process/参与者 ID 一致。
- Order + Items + COMMITTED + 两条 Outbox 原子提交。
- 恢复 Job 的 ABORTED + Outbox 原子性。
- 租约并发接管、丢租约停止、硬 deadline。
- Inventory 多 SKU 总表/明细/Stock/Quota 整体回滚。
- Marketing UserCoupon + OrderCoupon 所有顺序与乱序。
- Groupbuy 临时团可见性、成员计数幂等、Outbox。
- v2 producer/consumer/Schema 全字段一致。

当前单元测试没有触达 P0-1、P0-2、P0-3、P0-4、P0-6、P0-7，因此编译和测试成功并不矛盾。

---

## 10. 建议的完整修复顺序

### R0：冻结事实，不再继续扩功能

1. 保存当前工作区快照或提交到独立修复分支。
2. 暂停新增业务功能和继续扩展消息类型。
3. 把本文 P0/P1 转成勾选清单。
4. 不把 DeepSeek 的执行记录当阶段完成依据。

验收：能够随时回到当前版本；后续每一阶段都有独立 diff 和测试结果。

### R1：先修 Order 的 ID、订单聚合加载和事务边界

1. 显式插入预分配 `t_order.id`。
2. 修复数据库 ID 分配器重复/并发语义。
3. OrderRepository 完整加载 items。
4. Recovery 事务移入 TxSupport。
5. finishCommitted 校验真实订单。
6. acquire/renew 加 deadline，检查所有 lease CAS。
7. 三个写 RPC 固定 timeout/retries。
8. ACL 异常类型化。

必须新增：Order ID/Process/Tx/Lease 的真实数据库集成测试。R1 未过，不允许联调参与者。

### R2：修 Inventory

1. 回填 OrderInventory 生成 ID。
2. 实现明确墓碑工厂。
3. 修三条生命周期 fromStatus。
4. 检查所有 Stock/Quota CAS。
5. 收紧 Try 允许幂等状态。
6. 真实执行 backfill 和 orderId unique 迁移。
7. 停用旧盲目 ghost lock 决策路径。

验收：两 SKU 任一库存/额度失败时，总表、明细、库存和额度全部回滚；Confirm/Cancel 乱序、重复、空回滚和悬挂通过。

### R3：修 Marketing

1. 重写首次 reserve SQL。
2. 固化 UserCoupon/OrderCoupon 状态矩阵。
3. 所有操作带 orderId 所属校验和 version。
4. 修 lifecycle fromStatus 并检查所有影响行数。
5. 处理 Confirm/Use/Release/Restore 的合法乱序。
6. 只捕获重复键异常。

验收：一张券不可能被两个 orderId 使用；同 orderId 重试稳定；取消和退款能恢复正确券；不同 refundId 冲突。

### R4：把 Groupbuy 当成一个完整阶段重做

不要保留当前“Reservation 外形 + 旧 DomainService 实际执行”的混合实现。

1. 修真实表名、SPU 持久化和历史回填。
2. 明确 Team/Member/Reservation 的创建顺序和生成 ID 回填。
3. 实现 orderId 生命周期用例。
4. 实现成员状态 CAS 作为团队计数副作用门。
5. Confirm 初始化 expiry 和公开状态。
6. 实现 Groupbuy 本地 Outbox。
7. 用符合 v2 Schema 的 Integration Message 替换旧领域事件直发。
8. 实现真实 Ranking/Stats 投影和幂等事件表。
9. 删除旧 requestId bind/cancel/query 和 PendingOrderTimeoutScanJob。

验收：开团 Try 对外不可见；Commit 后一次性可见且可过期；Cancel 前置可形成墓碑；重复支付不增加 paidCount；最终成团/关闭事件只发一次业务效果。

### R5：收口 MQ 契约

1. 修所有本地 v2 Message 字段。
2. 修 Outbox schemaVersion。
3. 修两个 `$id`。
4. 扩展契约校验到 JSON Schema 和 Java round-trip。
5. 删除或正式化临时生成脚本。
6. 核对每个 producer、consumer、topic、tag、版本和业务幂等键。

### R6：删除双轨和整理 DDD 可读性

1. 删除已无引用的旧 Saga/requestId bind API。
2. 收口 Strategy 和 Pricing 为唯一实现。
3. Groupbuy Domain 移除 API DTO、跨服务 MQ 和同步读模型写入。
4. 清理全限定类名和重复依赖。
5. 保留旧数据库表的兼容读取策略时，要写清零运行时写入证明。

### R7：四服务故障注入验收

至少覆盖：

1. Inventory Try 成功、Marketing 业务失败。
2. Inventory/Marketing 成功、Groupbuy 业务失败。
3. 三个 Try 中任一个 RPC 超时但下游实际成功。
4. Try 中途 Order 崩溃且客户端不重试。
5. Order Commit 成功、三个 Confirm 消息任意丢失/重复/乱序。
6. Cancel 先到、Try 后到。
7. 同 requestId 双击和高并发。
8. 同 requestId 不同指纹。
9. owner 失去租约后旧执行者继续返回。
10. decision deadline 到期与前台重试竞争。
11. 两 SKU 中第二项库存或活动额度失败。
12. 支付、取消、成团、退款消息跨 Tag 乱序。

最终验收不应只看接口返回，还要核对四库状态、资源计数、Outbox 和最终 MQ 业务效果。

---

## 11. 最终验收红线

全部满足后，才可以称为“按共识完成 v2.1 创建订单 TCC”：

- [ ] 一个 requestId 只绑定一个服务端 orderId，不同指纹拒绝。
- [ ] Process、Order、Items、三个参与者、MQ 全部使用同一个 orderId。
- [ ] Try 之前完成规范化、权威计价和确定性校验。
- [ ] 三个 Try 幂等、空回滚、悬挂都有数据库级证明。
- [ ] COMMITTED 必然存在真实 Order 和完整 Items。
- [ ] ABORTED 必然有可重试发送的 Aborted Outbox。
- [ ] 参与者不按本地年龄擅自决定创建失败。
- [ ] Inventory 多 SKU 资源和状态绝不部分提交。
- [ ] Coupon 所有更新验证 orderId 归属。
- [ ] Groupbuy 开团临时态不公开，Confirm 后可见且可超时。
- [ ] TeamMember 首次状态迁移是团队计数的唯一副作用门。
- [ ] 所有 v2 消息运行时 Body、Schema、Header version 一致。
- [ ] Order 和 Groupbuy 的业务事务与对外消息由各自 Outbox 保证。
- [ ] 旧 requestId bind/cancel 和旧 Groupbuy 盲超时路径零运行时引用。
- [ ] 真实 MySQL 集成测试和四服务故障场景通过。

## 12. 最终判断

这版代码不是毫无价值，也不需要回到最初方案重新设计。它已经搭出了正确 TCC 的主要名词和模块，尤其是 Order Process/lease/TxSupport、三个参与记录、创建决定事件和多 SKU 数据结构，这些都可以继续使用。

但是当前实现尚未达到“部分细节不精准”的程度，而是存在会让首次下单就失败、ID 分裂、状态永远 CAS 不成功、消息体与契约不一致的硬错误。最合理的处理方式是保留设计骨架，按 R1→R5 逐阶段重新完成语义闭环，再做 R6 清理；不要让同一个 AI 会话一次性跨四服务自由修补全部问题。

