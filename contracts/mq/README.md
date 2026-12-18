# group-buy-market MQ 契约

这里描述的是代码当前真正使用的 MQ 线协议，不是共享 Java 消息包。

## 一句话模型

- 每个服务最多维护一个 `*-event-topic` 和一个 `*-command-topic`。
- Tag 就是 `messageType`，例如 `MarkOrderInventorySold`。
- **Body 只放该消息自己的 JSON payload**，消费者按自己的本地消息类反序列化。
- `messageId / source / businessKey` 放在 RocketMQ Header，不再套一层 JSON 信封。
- 生产者和消费者不共享 Java 类，只共同遵守这里的 JSON Schema。

这意味着 `MessageBuilder.withPayload(payloadJson)` 发送的是业务 Body；`setHeader(...)` 添加的是消息元数据，二者不会混成消费者的业务对象。

全部七个业务消息生产者（Order、Goods、Groupbuy、Payment、Refund、Fulfillment、User）统一使用本地 Outbox。Schema 文件名记录各消息当前的结构版本。各服务将 `traceparent`、`tracestate` 保存到 Outbox，逐条发送前恢复上下文，结束后恢复线程原上下文；RocketMQ 发送 Span 和传播上下文注入交给 Java Agent。无追踪上下文时仍正常投递，重试不改写已保存的上下文，业务 Body 和消费者接收方式不变。

Payment、Refund、Fulfillment、User 的消息发布端口统一为 Application 层的 `IntegrationMessagePublisher`，Infrastructure 的 `OutboxIntegrationMessagePublisher` 负责委托 Writer。业务状态和消息在同一本地事务提交。七个生产者都在提交后将消息 ID 交给有界线程池，业务线程无需等待 Broker。只有收到 `SEND_OK` 才标记为 `SENT`。线程池饱和、服务退出或发送失败时，扫描任务会补发数据库中到期的 `PENDING` 记录。

Payment、Refund、Fulfillment 用 `orderId` 作为 `businessKey` 和 `shardingKey`。支付成功按 `paymentNo` 去重，资金退款成功按 `refundNo` 去重，发货、送达和收货按 `orderId` 去重。售后进度、取消履约和退款尝试用 `Tag:refundNo:refundVersion` 表达同一次状态变更。Outbox 以 `(message_type, dedup_key)` 保证业务去重，投递重试沿用同一个 `messageId`。

## 哪些文件是权威来源

```text
contracts/mq/
├─ asyncapi.yaml              # Topic、Tag、当前活跃 Schema 版本
├─ schema/{owner}/*-vN.json   # payload 字段、生产者、消费者组、幂等键、合法样例
└─ check.py                   # 契约与 Java 消费者的一致性检查
```

每类消息只保留一份现行 Schema，由 `asyncapi.yaml` 的 `components.schemas.$ref` 指向。首次正式发布前，所有消息使用 `v1`，开发阶段的改动通过 Git 追溯。

早期“Body 统一信封”的生成器、公共信封和外置样例已经删除，避免与当前线协议并存。合法样例直接内嵌在每个活跃 Schema 的 `examples` 中。

## 当前契约

当前注册表包含 **13 个 Topic 和 33 类消息**。

- `UserBanned` 由 User 发布，Auth 消费并补写封禁标记。当前只支持永久封禁，使用 `userId` 作为业务键、分片键和去重键。
- 待发货转已售命令 `MarkOrderInventorySold` 只携带 `orderId`。释放库存命令 `ReleaseOrderInventory` 还需要 `reason`，库存逆向命令 `ReverseOrderInventory` 还需要 `refundNo` 和 `restock`。订单创建阶段的 TCC 决策由 `OrderCreationCommitted` 和 `OrderCreationAborted` 表达。
- `TeamSucceeded / TeamClosed` 的商品维度使用 `spuId`。开团、参团和成员释放只维护 Groupbuy 本地读模型，不进入 MQ。
- `OrderReadyToShip` 按订单明细合计件数累计 SPU 销量，供商品详情和搜索展示。
- Order 取消未付款订单后发送 `ClosePayment`。Payment 核实渠道结果，发现已付款仍发布 `PaymentSucceeded`，由 Order 决定是否发起系统退款。
- `RefundPayment` 由 Order（`refundSource=ORDER`）或 Refund（`refundSource=AFTER_SALES`）发出。Payment 将来源随退款流水持久化，资金结果事件带回相同来源。两边各自处理自己发起的退款。
- `FulfillmentCanceled` 和 `FulfillmentCancelRejected` 由 Refund 消费。Refund 每次推进售后状态都发布 `RefundStatusChanged` 快照。Order 按 `refundVersion` 忽略旧快照。`REFUNDING`、`SUCCESS`、`FAILED` 都必须携带 `restock`，第一条表明退款已获准的快照负责触发资源归还，后续进度不重复归还。
- `refundId` 是售后单的数字主键。跨服务资金处理和库存、团成员、优惠券的逆向命令统一使用字符串流水号 `refundNo`。系统退款没有售后单。

## 可靠性职责

- 生产端：业务事务与 Outbox 记录同事务提交，Dispatcher 提交 RocketMQ。
- 传输端：同一个 Outbox 记录重试时复用 `messageId`。
- 消费端：根据业务特点选择状态机/CAS、业务唯一键或 `messageId` 消费日志实现幂等。
- `businessKey` 用于定位和顺序键，不自动等于消费幂等键。

## 修改规则

1. 新增消息时，添加由对应服务负责的 `*-v1.json`，并在 `asyncapi.yaml` 登记。
2. 在首次正式发布前，消息结构变更直接更新 `v1` 文件。
3. Schema 的 `x-producer` 与 `x-consumers` 必须写真实服务和真实消费者组。
4. 生产者和消费者的 payload 结构必须与活跃 `$ref` 对齐，不依赖消息中的版本头做分支。
5. 生产者和全部消费者各自维护本地消息类，字段与 Schema 对齐。
6. 执行检查：

```bash
python contracts/mq/check.py
```

检查会验证 Schema 目录与注册表引用一致，并检查 `$id`、内嵌样例、精确 Tag、消费者类型和消费者组。
