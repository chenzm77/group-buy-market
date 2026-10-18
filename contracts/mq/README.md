# group-buy-market MQ 契约

这里描述的是代码当前真正使用的 MQ 线协议，不是共享 Java 消息包。

## 一句话模型

- 每个服务最多维护一个 `*.event.topic` 和一个 `*.command.topic`。
- Tag 就是 `messageType`，例如 `ConfirmInventory`。
- **Body 只放该消息自己的 JSON payload**，消费者按自己的本地消息类反序列化。
- `messageId / source / businessKey` 放在 RocketMQ Header，不再套一层 JSON 信封。
- 生产者和消费者不共享 Java 类，只共同遵守这里的 JSON Schema。

这意味着 `MessageBuilder.withPayload(payloadJson)` 发送的是业务 Body；`setHeader(...)` 添加的是消息元数据，二者不会混成消费者的业务对象。

全部六个业务消息生产者（Order、Goods、Groupbuy、Payment、Refund、Fulfillment）统一使用本地 Outbox，并移除 Outbox 表和消息头中的 `schemaVersion`。契约目录中的 v1/v2 仍是文档的结构版本，不要求消息携带版本号。各服务将 `traceparent`、`tracestate` 保存到 Outbox，逐条发送前恢复上下文，结束后恢复线程原上下文；RocketMQ 发送 Span 和传播上下文注入交给 Java Agent。无追踪上下文时仍正常投递，重试不改写已保存的上下文，业务 Body 和消费者接收方式不变。

Payment、Refund、Fulfillment 的消息发布端口统一为 Application 层的 `IntegrationMessagePublisher`，Infrastructure 的 `OutboxIntegrationMessagePublisher` 负责委托 Writer。业务状态和消息在同一本地事务提交；提交后立即尝试派发，5 秒一次的扫描任务每批补发 100 条。

这三个服务的 `businessKey / shardingKey` 均使用 `orderId`；`dedupKey` 使用 `Tag:业务标识`：支付成功用 `paymentNo`，支付退款及退款服务的事件/命令用 `refundNo`，履约发货/到货用 `orderId`。数据库仍以 `(message_type, dedup_key)` 唯一键防止重复生成同一业务消息；`messageId` 由 Writer 生成并在补发时复用。

## 哪些文件是权威来源

```text
contracts/mq/
├─ asyncapi.yaml              # Topic、Tag、当前活跃 Schema 版本
├─ schema/{owner}/*-vN.json   # payload 字段、生产者、消费者组、幂等键、合法样例
└─ check.py                   # 契约与 Java 消费者的一致性检查
```

判断某条消息当前是 v1 还是 v2，只看 `asyncapi.yaml` 的 `components.schemas.$ref`。目录中保留旧版本 Schema，不代表代码仍在使用旧版本。

早期“Body 统一信封”的生成器、公共信封和外置样例已经删除，避免与当前线协议并存。合法样例直接内嵌在每个活跃 Schema 的 `examples` 中。

## 当前版本边界

当前注册表是 **13 Topic / 35 messageType**。

- 下单最终决策：`OrderCreationCommitted / OrderCreationAborted` 仍为 v1。
- 库存、券、团成员的订单生命周期命令为 v2，只携带 `orderId`。
- `TeamSucceeded / TeamClosed` 为 v2，商品维度使用 `spuId`。开团、参团和成员释放只维护 Groupbuy 本地读模型，不进入 MQ。
- `OrderReadyToShip / OrderRefunded` 为 v2，销量按订单明细合计数量投影。
- 其余未发生破坏性字段变化的消息继续使用 v1。

## 可靠性职责

- 生产端：业务事务与 Outbox 记录同事务提交，Dispatcher 提交 RocketMQ。
- 传输端：同一个 Outbox 记录重试时复用 `messageId`。
- 消费端：根据业务特点选择状态机/CAS、业务唯一键或 `messageId` 消费日志实现幂等。
- `businessKey` 用于定位和顺序键，不自动等于消费幂等键。

## 修改规则

1. 新增或破坏性修改消息时，先新增 `*-vN.json`，禁止原地改变已发布版本语义。
2. 在 `asyncapi.yaml` 切换活跃 `$ref`。
3. Schema 的 `x-producer` 与 `x-consumers` 必须写真实服务和真实消费者组。
4. 生产者和消费者的 payload 结构必须与活跃 `$ref` 对齐，不依赖消息中的版本头做分支。
5. 生产者和全部消费者各自维护本地消息类，字段与 Schema 对齐。
6. 执行检查：

```bash
python contracts/mq/check.py
```

检查会验证活跃 Schema、`$id`、内嵌样例、精确 Tag、消费者类型，以及 Schema 声明的消费者组是否和 Java 代码一致。
