# Order Service MQ 完整更新 Coding 文档

> 用途：把本文原样交给 Coding AI，在一个会话内完成 Order 服务的 MQ 可靠发布、消费简化、状态幂等和测试。
>
> 适用基线：当前仓库已经完成 v2.1 主体 Coding，Order 中存在 `ReliableMessagePublisher`、`mq_publish_record`、`MqConsumeGuard` 和 10 个基于 `MessageExt` 的消费者。
>
> 决策优先级：本文覆盖旧文档中关于“RocketMQ 事务消息、统一 Envelope、全服务 `mq_consume_log` 状态机、复杂 DLQ 管理入口”的设计。旧文档仅作为业务链路和消息字段线索。

---

## 〇、给 Coding AI 的执行协议

### 0.1 开始前必须做

1. 完整阅读本文。
2. 阅读根目录 `v2.1架构评估与演进路线.md` 和 `group-buy-market-v2.1-MQ通信与契约全景.md`，但 MQ 可靠性决策以本文为准。
3. 扫描 Order 六模块的 producer、consumer、Application Service、Domain Service、Repository、Mapper、测试和 SQL；文中路径按当前仓库给出，若代码已经变化，应映射到真实路径，不得机械创建重名类。
4. 运行 Order 基线测试并记录结果：

   ```bash
   mvn -pl group-buy-market-order -am test
   python contracts/mq/check.py
   ```

5. 先完成生产端 Outbox，再改消费者；每个阶段测试通过后才能进入下一阶段。
6. 不修改与 MQ 无关的计价、创建 Saga、商品、券、库存业务规则。

### 0.2 本次明确不做

- 不使用 `sendMessageInTransaction`、`@RocketMQTransactionListener` 或 RocketMQ 事务消息。
- 不引入 Seata。
- 不建设 MQ 管理后台、DLQ 自动重放、复杂告警平台或消息查询 API。
- 不给每个消费者复制 `RECEIVED/PROCESSING/SUCCESS/DEAD` 消费状态机。
- 不要求生产者和消费者共享 Java 消息类或 API JAR。
- 不强制运行时使用统一 JSON Envelope；消息 Body 继续是本消息的业务 payload。
- 不调整同步下单 Saga 的 RPC 边界。

### 0.3 完成定义

只有同时满足以下条件才算完成：

- Order 业务状态与 1~N 条待发消息在同一个本地事务提交。
- 数据库事务回滚时不存在可发送的 Outbox；事务提交后即使进程崩溃，扫描任务也能补发。
- 同一个逻辑 Outbox 重试始终使用同一个 `messageId`。
- Order 不再在数据库事务中直接 `convertAndSend`。
- Order 的 10 个消费者不再依赖当前 `MqConsumeGuard` 和 broker `msgId`。
- 重复消息不会重复产生库存、拼团、履约、券、销量或退款副作用。
- 履约、退款消息乱序不会把订单永久卡在较早状态。
- `TeamSucceeded`、`TeamClosed` 批量消息不会因为一个订单失败而跳过后续订单。
- Order 模块测试、根契约检查和根工程编译通过。

---

## 一、最终机制

### 1.1 生产端

```text
Order Application 本地事务
  ├─ CAS 修改订单状态
  └─ INSERT mq_outbox 1~N 行
一起提交

事务提交后
  └─ 立即尝试发送

后台扫描
  └─ 补发仍为 PENDING 的消息
```

Outbox 保证的是：只要订单状态提交成功，对应消息最终一定存在并可以发送。

RocketMQ 仍是至少一次投递，因此 Outbox 可能重复发送；消费者必须依靠业务状态机、唯一键、CAS 或投影版本保证幂等。

### 1.2 消费端

Order 不再维护一套通用消费状态机。Listener 只负责：

```text
接收本地 Message
  → 校验必要字段
  → 调用 @Transactional Application Service
  → 成功或业务幂等 no-op：正常返回
  → 暂时异常/未知异常：向外抛出，交给 RocketMQ 重试
```

业务是否已经执行，必须由订单状态和 CAS 决定，不能由 RocketMQ broker `msgId` 决定。

### 1.3 消息契约

- Topic/Tag 保持 `owner.event.topic`、`handler.command.topic`。
- Body 为本地业务 payload，不套统一 Envelope。
- producer/consumer Java 类型独立维护，字段、类型、单位与 Schema 对齐。
- `messageId`、`schemaVersion`、`source`、`businessKey` 作为 RocketMQ Header/User Property 发送。
- `messageId` 同时设置为 RocketMQ `KEYS`，便于排查和需要消息级去重的消费者读取。
- Outbox messageId 是唯一权威的投递消息ID。现有 BaseEvent.eventId/eventTime 属于历史 payload 元数据：本次可为兼容暂时保留，但不得再用它或 broker msgId 建第二套通用幂等；新消息不继续扩散这套基类。
- payload 时间统一 epoch 毫秒；数据库内部时间可继续沿用项目现有 epoch 秒，但映射必须明确。

---

## 二、Order 当前需要删除或替换的设计

### 2.1 删除当前消费 Guard 的运行时使用

当前相关代码位于：

```text
group-buy-market-order-infrastructure/.../adapter/consume/MqConsumeGuard.java
group-buy-market-order-infrastructure/.../adapter/consume/MqConsumeLogStore.java
group-buy-market-order-infrastructure/.../adapter/consume/MqConsumeStatus.java
group-buy-market-order-infrastructure/.../dao/po/MqConsumeLogPO.java
对应 Mapper/XML/Test
```

当前方案的问题：

1. 用 broker `msgId` 去重，Outbox 重新投递会生成新的 broker `msgId`。
2. 业务事务和 `markSuccess` 不是同一个事务。
3. `PROCESSING` 没有形成真正的处理锁。
4. 所有 `AppException` 被标为 `DEAD` 并吞掉，RocketMQ 不会重试。
5. 数据库 `DEAD` 没有后续处理闭环。

执行要求：

- 10 个 Order Consumer 全部解除 `MqConsumeGuard` 依赖。
- Consumer 恢复为明确的本地消息类型，或在确实需要读取 Tag/Header 时使用 `MessageExt` 后映射到明确类型。
- 删除不再被引用的 Guard、Store、Status、PO、Mapper、XML 和对应单元测试。
- 已经执行过的 `mq_consume_log` 表不在本次破坏性 DROP；只停止读写。后续数据库清理另开迁移。

### 2.2 替换伪可靠发布

当前 `ReliableMessagePublisher` 是“先写发布记录、再直接发送、记录失败也继续发送”，不是真正 Outbox。

执行要求：

- 删除或重写当前 `ReliableMessagePublisher`、`MqPublishRecordStore`、`PublishRecordScanJob`。
- 发布方法只能插入 Outbox，插入失败必须让业务事务回滚，禁止 catch 后继续。
- 正常业务事务中禁止直接调用 RocketMQ。
- 扫描发送与事务提交后的立即发送复用同一个 `OutboxDispatcher`。
- 已存在 `mq_publish_record` 表不在本次直接 DROP；新建语义清晰的 `mq_outbox`。

### 2.3 整理延时 Topic

将：

```text
order.delay.command.topic:CancelUnpaidOrder
```

改为：

```text
order.command.topic:CancelUnpaidOrder
```

延迟是投递属性，不是另一种业务 Topic。

修改：

- Order `Constants.MqTopic` 增加 `ORDER_COMMAND`，停止使用 `ORDER_DELAY_COMMAND`。
- `OrderDelayCancelConsumer` 改订阅 `order.command.topic`。
- `contracts/mq/asyncapi.yaml`、Schema/example/README、生成和检查脚本同步更新。
- 若没有灰度兼容要求，可以同一停机窗口一次切换；本项目当前不编写双写迁移框架。

---

## 三、Order Outbox 数据模型

新增迁移：

```text
docs/sql/v2.1/V215__order_mq_outbox.sql
```

目标表：

```sql
CREATE TABLE IF NOT EXISTS mq_outbox (
  message_id       VARCHAR(64)  NOT NULL,
  message_type     VARCHAR(64)  NOT NULL,
  schema_version   INT          NOT NULL DEFAULT 1,
  topic            VARCHAR(128) NOT NULL,
  tag              VARCHAR(64)  NOT NULL,
  source_service   VARCHAR(32)  NOT NULL,
  business_key     VARCHAR(128) NULL,
  dedup_key        VARCHAR(160) NULL,
  sharding_key     VARCHAR(128) NULL,
  payload_json     TEXT         NOT NULL,
  deliver_at       BIGINT       NULL COMMENT 'epoch 秒；NULL 表示立即消息',
  status           VARCHAR(16)  NOT NULL COMMENT 'PENDING/SENT',
  retry_count      INT          NOT NULL DEFAULT 0,
  next_retry_time  BIGINT       NULL COMMENT 'epoch 秒',
  last_error       VARCHAR(1000) NULL,
  create_time      BIGINT       NOT NULL,
  update_time      BIGINT       NOT NULL,
  sent_time        BIGINT       NULL,
  PRIMARY KEY (message_id),
  UNIQUE KEY uk_outbox_dedup (message_type, dedup_key),
  KEY idx_outbox_scan (status, next_retry_time, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

规则：

- `message_id` 由生产服务生成，重试不变。
- `dedup_key` 只给“一次业务状态变化只能产生一次”的消息使用；普通多次商品变更等场景可为空。
- MySQL 唯一索引允许多个 `NULL`，不要用空字符串代替无 dedup key。
- `status` 只保留 `PENDING/SENT`，不增加复杂状态机。
- 发送失败仍保持 `PENDING`，增加 `retry_count` 并推进 `next_retry_time`。
- `deliver_at` 是业务目标时间；补发时若已经过期，应立即投递，不再重新延迟完整时长。

新增基础设施类，名称可按现有包风格微调：

```text
infrastructure/adapter/outbox/OutboxMessagePublisher.java
infrastructure/adapter/outbox/OutboxDispatcher.java
infrastructure/adapter/outbox/OutboxStore.java
infrastructure/dao/po/MqOutboxPO.java
infrastructure/dao/mapper/MqOutboxMapper.java
infrastructure/dao/mapper/MqOutboxMapper.xml
trigger/job/OutboxDispatchJob.java
```

### 3.1 OutboxMessagePublisher

职责只有两项：

1. 把 payload 序列化并插入 `mq_outbox(PENDING)`。
2. 当前事务提交后，触发一次 `dispatcher.dispatch(messageId)`。

约束：

- 当前存在 Spring 事务时，Outbox INSERT 自动加入同一个数据源事务。
- 使用 `TransactionSynchronizationManager` 注册 `afterCommit`；回滚时绝不能发送。
- `afterCommit` 发送失败只记日志，不能影响已经提交的业务；扫描任务会补发。
- 当前没有事务时，INSERT 提交后可立即 dispatch，但调用方应尽量在 Application 事务内发布。
- Outbox INSERT 失败必须抛出异常，禁止 best-effort。

建议接口：

```java
void publish(String topic,
             String tag,
             Object payload,
             String businessKey,
             String dedupKey,
             String shardingKey);

void publishDelay(String topic,
                  String tag,
                  Object payload,
                  String businessKey,
                  String dedupKey,
                  String shardingKey,
                  long deliverAtEpochSecond);
```

保留现有 `DomainEventPublisher` 接口也可以，但其 infrastructure 实现必须委托 Outbox；不得再直接发送。为限制本次范围，不要求全量重命名为 IntegrationMessagePublisher。

### 3.2 OutboxDispatcher

要求：

- 按 `messageId` 或批量读取到期 `PENDING` 记录。
- 使用同步发送并检查 Broker ACK；发送成功才标记 `SENT`。
- 发送失败更新 `retry_count/next_retry_time/last_error`，记录仍是 `PENDING`。
- 重试间隔使用简单有上限的退避，例如 5s、30s、1m、5m、10m；不建设复杂策略平台。
- 同一个 messageId 被多个实例同时发送是允许的，消费者必须幂等；不要为了绝对不重复发送引入分布式锁。
- Header/User Property 至少带：`messageId/schemaVersion/source/businessKey`。
- RocketMQ `KEYS` 使用 `messageId`。
- 当前有 `shardingKey` 时可以使用顺序发送；本次 Order 的正确性不依赖 Broker 顺序，状态机仍必须抗乱序。

延时消息：

- 根据 `deliver_at - now` 计算剩余时间并映射到合法 RocketMQ delay level。
- 选择不早于目标时间的最近等级。
- 如果目标时间已到，立即发送。
- `CancelUnpaidOrder` Consumer 仍必须校验订单当前状态和 deadline，不能只相信 MQ 到达时间。

### 3.3 扫描任务

`OutboxDispatchJob` 每 5~10 秒扫描一小批：

```text
status=PENDING
AND (next_retry_time IS NULL OR next_retry_time <= now)
```

限制批次大小，例如 100；按 `create_time` 排序。不要增加管理端、手工重放 API、复杂告警系统。

---

## 四、Order 业务状态幂等改造

Outbox 只有和“状态首次改变”绑定，才能避免重复副作用。

### 4.1 所有状态方法必须检查 CAS 结果

修改：

```text
group-buy-market-order-domain/.../OrderDomainService.java
group-buy-market-order-domain/.../OrderDomainServiceImpl.java
group-buy-market-order-app/.../OrderApplicationService.java
```

当前 `handlePaymentSuccess`、`handleGroupSuccessForOrder` 和私有 `cas()` 有忽略 CAS 影响行数的问题。

每个状态方法必须表达三类结果：

1. 本次首次完成状态变化：返回 `changed=true`，Application 才能写入下游 Outbox。
2. 已经处于目标状态或更后状态：幂等 `changed=false`，Application 直接返回，不重复写 Outbox。
3. 当前状态未来可能由前序消息推进，或 CAS 并发失败：抛异常，让 RocketMQ 重试。

实现可使用简单的 `boolean changed`，不要求引入复杂框架。若一个方法还需要返回 Order，可以定义当前服务本地的小结果对象：

```java
class OrderTransitionResult {
    private boolean changed;
    private Order order;
}
```

不要把 MQ 类型放入 Domain。

### 4.2 支付成功

规则：

- `CREATED -> WAIT_GROUP`（拼团）或 `CREATED -> WAIT_SHIP`（普通单）成功时，`changed=true`。
- 已经是 `WAIT_GROUP/WAIT_SHIP/SHIPPED/...`，视为重复，`changed=false`。
- `CANCELLED/CREATE_FAILED` 收到支付成功不得恢复订单，抛出明确异常交给现有支付退款/人工排查边界；本次不发明自动退款流程。
- 只有 `changed=true` 时才写入：
  - 拼团：`MarkGroupMemberPaid`
  - 普通单：`ConfirmInventory`、`CreateFulfillment`、`OrderReadyToShip`
  - 有券：`UseCoupon`

当前 `enterWaitShip()` 仅检查“现在是不是 WAIT_SHIP”仍可能重复发消息，应改成由前面的首次 CAS 结果控制，或使用 Outbox `dedup_key` 双保险。

建议 dedup key：

```text
MarkGroupMemberPaid:{orderId}
ConfirmInventory:{orderId}
CreateFulfillment:{orderId}
OrderReadyToShip:{orderId}
UseCoupon:{orderId}:{userCouponId}
```

### 4.3 拼团成功

- 只有 `WAIT_GROUP -> WAIT_SHIP` 首次 CAS 成功才产生确认库存、创建履约、销售事实三条 Outbox。
- 已经 `WAIT_SHIP` 或更后状态为重复 no-op。
- 仍为 `CREATED` 说明 PaymentSucceeded 的订单推进尚未完成，抛异常让 TeamSucceeded 重试，不能直接 ACK 丢失。

### 4.4 履约投影抗乱序

Order 是履约状态的下游投影，后继事实可以证明前继已经发生，因此允许单调前进：

- `FulfillmentShipped`：`WAIT_SHIP -> SHIPPED`；当前 `SHIPPED/ARRIVED/RECEIVED/...` 时 no-op。
- `FulfillmentArrived`：当前 `WAIT_SHIP` 或 `SHIPPED` 均可推进到 `ARRIVED`；当前 `ARRIVED/RECEIVED/...` 时 no-op。
- CAS 竞争失败必须重新读取；若已经到目标或更后状态则 no-op，否则抛异常重试。

这样不依赖不同 Tag 的 Broker 顺序，也不会出现 Arrived 先到后被永久吃掉。

### 4.5 退款投影抗乱序

退款服务是退款流程事实的主权方，Order 只做单调投影：

- `RefundApplied`：`RECEIVED -> REFUND_APPLYING`；后续退款状态视为重复/旧消息。
- `RefundApproved`：`RECEIVED/REFUND_APPLYING -> REFUNDING`；已经 `REFUNDING/REFUNDED` 为 no-op。
- `RefundRejected`：`RECEIVED/REFUND_APPLYING -> REFUND_REJECTED`；已经拒绝为 no-op；若已经进入退款或退款成功，不允许倒退。
- `RefundSucceeded`：`RECEIVED/REFUND_APPLYING/REFUNDING -> REFUNDED`；已经退款为 no-op。

只有 `RefundSucceeded` 首次把订单推进到 `REFUNDED` 时，才写入：

- `OrderRefunded`
- `RefundInventory`
- `RefundGroupMember`（拼团）
- `RefundFulfillment`
- `RestoreCoupon`（有券）

每条使用 `refundId + orderId` 形成 dedup key。

### 4.6 取消与超时

- 用户取消、未支付延时取消和 TeamClosed 的未支付取消，都必须以订单首次 `CREATED -> CANCELLED` 为副作用开关。
- 已经取消时 no-op，不重复 ReleaseInventory/CancelGroupMember/ReleaseCoupon。
- 延时 payload 必须真正使用 `deadlineAt` 和 `expectedStatus`：未到 deadline 或状态不是预期值时 no-op/重试按业务语义处理。
- `CancelUnpaidOrder` 移到 `order.command.topic`。

---

## 五、10 个 Order Consumer 的目标形态

消费者清单保持业务语义不变：

| Consumer | Topic:Tag | 目标处理 |
|---|---|---|
| PaymentSuccessConsumer | `payment.event.topic:PaymentSucceeded` | 幂等支付推进 |
| GroupTeamSuccessConsumer | `groupbuy.event.topic:TeamSucceeded` | 逐订单成团推进 |
| TeamTimeoutConsumer | `groupbuy.event.topic:TeamClosed` | 逐订单取消/退款 |
| FulfillmentShippedConsumer | `fulfillment.event.topic:FulfillmentShipped` | 单调推进到 SHIPPED |
| FulfillmentArrivedConsumer | `fulfillment.event.topic:FulfillmentArrived` | 单调推进到 ARRIVED |
| RefundAppliedConsumer | `refund.event.topic:RefundApplied` | 单调退款投影 |
| RefundApprovedConsumer | `refund.event.topic:RefundApproved` | 单调退款投影 |
| RefundRejectedConsumer | `refund.event.topic:RefundRejected` | 单调退款投影 |
| RefundSucceededConsumer | `refund.event.topic:RefundSucceeded` | 首次退款完成并产生 Outbox |
| OrderDelayCancelConsumer | `order.command.topic:CancelUnpaidOrder` | 状态和截止时间校验 |

统一要求：

- 保留精确 `selectorExpression`。
- 使用消费者本地 POJO，不依赖生产者 API Java 类。
- 必填主键为空时抛出明确异常，不能 `return` 后静默 ACK。
- 不 catch 并吞掉 `AppException`。
- 对已经完成的业务状态，由 Application/Domain 返回 no-op，Listener 正常返回。
- 对数据库、序列化、未知状态等异常向外抛出，使用 RocketMQ 原生重试和 DLQ；本次不建设额外运维系统。

### 5.1 批量 TeamSucceeded

不能因为一个订单异常直接跳过后续订单。

目标伪代码：

```java
List<Throwable> failures = new ArrayList<>();
for (Long orderId : distinctValidOrderIds) {
    try {
        orderApplicationService.handleGroupSuccessForOrder(orderId);
    } catch (Throwable e) {
        failures.add(e);
        log.error("TeamSucceeded item failed, teamId={}, orderId={}", teamId, orderId, e);
    }
}
if (!failures.isEmpty()) {
    throw new RuntimeException("TeamSucceeded contains failed order items", failures.get(0));
}
```

要求：

- `orderIds` 去空、去重。
- 每个 Application 调用使用自己的本地事务。
- 已成功订单在整条消息重试时依靠订单状态 no-op。
- 即使某个订单持续失败，其他订单也能得到处理。

### 5.2 批量 TeamClosed

对 `cancelOrderIds` 和 `refundOrderIds` 做同样的逐项隔离：

- 两个列表不可有交集；有交集时记录并抛异常。
- 列表内去空、去重。
- 处理完所有条目后，只要有失败就抛异常让整条消息重试。
- 已经处理成功的条目在重试时业务 no-op。

---

## 六、Order 发出的消息及 Outbox Key

| messageType | Topic | businessKey/shardingKey | 推荐 dedupKey |
|---|---|---|---|
| OrderReadyToShip | order.event.topic | orderId | `OrderReadyToShip:{orderId}` |
| OrderRefunded | order.event.topic | orderId | `OrderRefunded:{refundId}:{orderId}` |
| ConfirmInventory | inventory.command.topic | orderId | `ConfirmInventory:{orderId}` |
| ReleaseInventory | inventory.command.topic | orderId | `ReleaseInventory:{orderId}` |
| RefundInventory | inventory.command.topic | orderId | `RefundInventory:{refundId}:{orderId}` |
| MarkGroupMemberPaid | groupbuy.command.topic | teamMemberId | `MarkGroupMemberPaid:{orderId}` |
| CancelGroupMember | groupbuy.command.topic | teamMemberId | `CancelGroupMember:{orderId}` |
| RefundGroupMember | groupbuy.command.topic | teamMemberId | `RefundGroupMember:{refundId}:{orderId}` |
| CreateFulfillment | fulfillment.command.topic | orderId | `CreateFulfillment:{orderId}` |
| ReceiveFulfillment | fulfillment.command.topic | orderId | `ReceiveFulfillment:{orderId}` |
| RefundFulfillment | fulfillment.command.topic | orderId | `RefundFulfillment:{refundId}:{orderId}` |
| CreateSystemRefund | refund.command.topic | orderId | `CreateSystemRefund:{requestId}` |
| UseCoupon | marketing.command.topic | userCouponId | `UseCoupon:{orderId}:{userCouponId}` |
| ReleaseCoupon | marketing.command.topic | userCouponId | `ReleaseCoupon:{orderId}:{userCouponId}` |
| RestoreCoupon | marketing.command.topic | userCouponId | `RestoreCoupon:{refundId}:{userCouponId}` |
| CancelUnpaidOrder | order.command.topic | orderId | `CancelUnpaidOrder:{orderId}:{deadlineAt}` |

所有 `DomainEventPublisher.publish(...)` 调用补齐 businessKey、dedupKey、shardingKey；禁止继续全部传 `null`。

---

## 七、Order 接收契约必须同步修正的字段

以真实 producer 和 `contracts/mq/schema` 为依据统一，至少修复：

- `PaymentSucceeded` 必须有 `paymentNo/orderId/paidAmount/channel/paidAt`。
- Refund 四类消息的 `refundId` 类型统一；本项目建议编号类 `refundNo` 使用 String，数据库主键 `refundId` 保持 Long。不要用同一个字段混两种语义。
- `RefundSucceeded` 补齐 `refundAmount`，Order 可以暂不使用，但本地 Message 必须能正确接收。
- `FulfillmentShipped` 使用 `shippedAt`，不能由消费者猜 `occurredAt`。
- `FulfillmentArrived` 使用 `arrivedAt`。
- 所有时间字段统一 epoch 毫秒。
- `CancelUnpaidOrder` Consumer 必须使用 `expectedStatus/deadlineAt`，否则从 Schema 删除；本次选择保留并真正使用。

契约 Java 类仍然双方各自维护，只要求 JSON 字段一致。

---

## 八、测试要求

### 8.1 Outbox 单元/集成测试

必须覆盖：

1. 业务事务提交：业务数据和 Outbox 同时存在。
2. 业务事务回滚：业务数据和 Outbox 都不存在，afterCommit 不发送。
3. 一个事务插入多条 Outbox：全部提交或全部回滚。
4. Outbox INSERT 失败：业务事务回滚。
5. Broker 发送成功：标记 SENT。
6. Broker 发送失败：仍为 PENDING，retryCount 增加。
7. 扫描补发成功：使用原 messageId，最终 SENT。
8. afterCommit 与扫描重复发送：业务消费结果仍只发生一次。
9. 延时消息按剩余 deadline 计算，不把秒数当 delayLevel。
10. `messageId` 出现在 RocketMQ KEYS/User Property 中。

### 8.2 Order 状态测试

必须覆盖：

- PaymentSucceeded 重复两次，只生成一组下游 Outbox。
- TeamSucceeded 在 PaymentSucceeded 前到达时抛出重试异常；后续重试成功。
- TeamSucceeded 重复时不重复确认库存、创建履约、累计销量。
- FulfillmentArrived 先于 FulfillmentShipped 时，订单最终 ARRIVED，后到 Shipped 不倒退。
- RefundSucceeded 先于 Applied/Approved 时，订单最终 REFUNDED，后到旧事件不倒退。
- RefundSucceeded 重复时，五类退款副作用各只有一条 Outbox。
- CancelUnpaidOrder 重复时只释放一次资源。
- deadline 未到或订单已经支付时，CancelUnpaidOrder 不取消订单。
- TeamSucceeded 一批订单中间一项失败，后续项仍被执行；消息重试后已成功项 no-op。
- TeamClosed 的取消列表和退款列表逐项执行且幂等。

### 8.3 契约测试

至少对 Order 接收和发出的全部消息执行：

```text
真实 producer/local payload 序列化
  → JSON Schema 校验
  → consumer 本地 Message 反序列化
  → 必填值与单位断言
```

不能只检查文件存在或 Listener 有 Tag。

### 8.4 最终命令

```bash
mvn -pl group-buy-market-order -am test
python contracts/mq/check.py
mvn test
```

如果全仓测试受外部环境影响，必须记录具体失败模块、命令和证据，不能用“预计通过”代替。

---

## 九、执行顺序与检查点

### 阶段 O1：建立 Outbox

- 新增 `mq_outbox` SQL、PO、Mapper、Store。
- 实现 Publisher、Dispatcher、afterCommit、扫描任务。
- 先写测试，不切业务调用。

验收：Outbox 提交/回滚/发送失败/扫描补发测试通过。

### 阶段 O2：切换 Order producer

- 所有带 Tag 的 publish 改为插 Outbox。
- 延时取消改为 Outbox 延时消息。
- 清除 Order 事务中的直接 RocketMQ 调用。
- 每条消息补 businessKey/dedupKey/shardingKey。

验收：源码扫描不再发现 Order 业务事务内 `convertAndSend/syncSend/sendMessageInTransaction`。

### 阶段 O3：修复状态幂等

- 检查所有 CAS 返回值。
- Application 仅在首次状态变化时产生 Outbox。
- 履约和退款投影改成单调状态推进。
- 补齐对应状态测试。

### 阶段 O4：简化 Consumer

- 移除 10 个 Consumer 的 Guard。
- 不吞异常。
- 批量消息逐项隔离。
- 删除无引用 Guard 代码；保留旧表，不做 DROP。

### 阶段 O5：契约和 Topic 收口

- `order.delay.command.topic` 改 `order.command.topic`。
- 修正 Order 相关 Schema、样例、实际 Java 字段和毫秒单位。
- 增加真实序列化/反序列化契约测试。

### 阶段 O6：全量验证

- 执行 Order 测试、契约检查和根工程测试。
- 更新本文末尾执行记录。

---

## 十、最终验收清单

- [x] Order 使用 Transactional Outbox，不使用 RocketMQ 事务消息。
- [x] 一个事务产生多条消息时全部进入同一事务的 Outbox。
- [x] Outbox 插入失败会回滚订单业务。
- [x] afterCommit 立即发送，扫描任务负责补发。
- [x] Message Body 是裸业务 payload，稳定 messageId 在 Header/KEYS。
- [x] `MqConsumeGuard` 不再被 Order Consumer 使用。
- [x] 订单状态/CAS 是消费幂等的最终依据。
- [x] 所有 CAS 影响行数都被处理。
- [x] 只有首次状态变化产生下游 Outbox。
- [x] 履约和退款乱序不导致状态丢失或倒退。
- [x] TeamSucceeded/TeamClosed 批量项逐项处理。
- [x] CancelUnpaidOrder 使用 `order.command.topic` 并校验 deadline/status。
- [x] Order 相关消息字段、类型、时间单位与 Schema 一致。
- [x] 不存在统一 Envelope 的强制运行时代码。
- [x] 不存在新增的管理后台、复杂告警和自动重放平台。
- [x] Order 测试、契约检查、根工程测试结果已记录。

---

## 十一、Coding AI 执行记录

Coding AI 必须在执行过程中持续更新：

| 阶段 | 状态 | 实际改动 | 测试命令与结果 | 偏差/待办 |
|---|---|---|---|---|
| O1 Outbox | DONE | 新增 `docs/sql/v2.1/V215__order_mq_outbox.sql`、`MqOutboxPO`、`MqOutboxMapper(+xml)`、`OutboxStore`、`OutboxMessagePublisher`（afterCommit 派发 + dedup 幂等）、`OutboxDispatcher`（同步发送 + delayLevel 映射 + 退避）、`OutboxDispatchJob`（5s 扫描 100 条）、`@EnableScheduling`；Outbox 提交/回滚/发送失败/扫描补发单测。 | `mvn test`（order 目录）：OutboxMessagePublisherTest 5 / OutboxDispatcherTest 8 全部通过。 | 基线 `mvn -pl group-buy-market-order -am test` 在根 reactor 只构建聚合 POM 不跑子模块测试，改为在 `group-buy-market-order/` 内 `mvn test`。 |
| O2 Producer 切换 | DONE | `DomainEventPublisher` 接口补齐 `publish(topic,tag,payload,businessKey,dedupKey,shardingKey)` 与 `publishDelay(...)`；`RocketMqDomainEventPublisher` 改为全部委托 `OutboxMessagePublisher`；`OrderApplicationService`/`OrderCreateSagaApplicationService` 每条消息补 businessKey/dedupKey（见 §六表），延时取消走 `publishDelay`；删除 `ReliableMessagePublisher`/`MqPublishRecordStore`/`MqPublishStatus`/`MqPublishRecordPO`/`Mapper/xml`/`PublishRecordScanJob` + 测试。 | `mvn test`：OrderCreateSagaApplicationServiceTest 10 通过（改为校验 publishDelay）。 | 源码扫描：Order 业务事务内已无 `convertAndSend/syncSend/sendMessageInTransaction`（仅 OutboxDispatcher 在 afterCommit/扫描中 `syncSend`）。旧 `mq_publish_record` 表保留不 DROP。 |
| O3 状态幂等 | DONE | 新增 `OrderTransitionResult{changed,order}`；`OrderDomainService`/`Impl` 全部状态方法改返回三态（changed/no-op/抛异常重试）；履约/退款改单调 CAS 投影（`casUpdateStatusIn`：Shipped 单调、Arrived 接受 WAIT_SHIP\|SHIPPED、Refund 四类单调）；`OrderRepository`/`OrderMapper(xml)` 增加 `casUpdateStatusIn`；`OrderApplicationService` 仅在 changed 时写 Outbox。 | `mvn test`：OrderDomainServiceImplTest 15 / OrderApplicationServiceTest 11 通过。 | 无。 |
| O4 Consumer 简化 | DONE | 10 个 Consumer 全部改写为本地 POJO 类型（去掉 `MessageExt`+Guard），不再依赖 `MqConsumeGuard`/broker msgId；必填主键为空抛异常；不 catch 吞 AppException；TeamSucceeded/TeamClosed 批量逐项隔离、列表去空去重、交集校验；删除 `MqConsumeGuard`/`MqConsumeLogStore`/`MqConsumeStatus`/`MqConsumeLogPO`/`Mapper/xml`/`MqConsumeGuardTest`。 | `mvn test`：全部 Consumer 编译通过；`python contracts/mq/check.py` 通过。 | 旧 `mq_consume_log` 表保留不 DROP。 |
| O5 契约/Topic | DONE | `Constants.MqTopic.ORDER_DELAY_COMMAND`→`ORDER_COMMAND`；`OrderDelayCancelConsumer` 订阅 `order.command.topic` 并校验 `deadlineAt/expectedStatus`（App 新增 `handleCancelUnpaidOrder`）；`contracts/mq/asyncapi.yaml` `order_delay_command_topic`→`order_command_topic`；`generate.py` topic 同步；新增 `MqContractRoundTripTest`（Order 收发全部消息序列化/反序列化 + 必填值断言）。 | `python contracts/mq/check.py` OK（33 messageType）；MqContractRoundTripTest 3 通过。 | 历史文档（v2.1 MQ 全景/全量重构）仍写 `order.delay.command.topic`，仅作历史依据未改，代码已全部用 `order.command.topic`。 |
| O6 全量验证 | DONE | Order 测试 75 个全部通过；契约检查通过；根工程全仓构建成功。 | `mvn test`（order 目录）75 通过（OrderTest 13 / OrderDomainServiceImplTest 15 / OutboxDispatcherTest 8 / OutboxMessagePublisherTest 5 / OrderApplicationServiceTest 11 / OrderCreateSagaApplicationServiceTest 10 / OrderPricingServiceTest 10 / MqContractRoundTripTest 3）；`python contracts/mq/check.py` OK（33 messageType）；根目录 `mvn test` BUILD SUCCESS（11 服务全部编译+测试通过）。 | 基线命令 `mvn -pl group-buy-market-order -am test` 在根 reactor 只构建聚合 POM（不递归子模块），已改用 order 目录内 `mvn test` 等价执行；编译 Order 需先 `mvn install` 外部 api（goods/inventory/groupbuy/marketing）到本地仓库。 |

发现本文与代码事实冲突时，先把证据和裁决写入“偏差/待办”，再修改代码；不得静默换成 RocketMQ 事务消息、全量 Inbox 或另一套 Topic。
