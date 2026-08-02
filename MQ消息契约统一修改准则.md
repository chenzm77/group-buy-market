# MQ 消息契约统一修改准则

## 目标

本次改造目标是统一整个 `group-buy-market` 项目中各微服务之间的 MQ 消息契约定义、命名、依赖方向和分层职责，解决当前存在的以下问题：

- MQ 生产者和消费者各自定义消息类，导致消息结构和语义不一致。
- 有些跨服务消息定义在 `domain` 模块，有些定义在 `api` 模块，边界混乱。
- 有些消息命名为 `DTO`，有些命名为 `Event`，无法从名称判断消息语义。
- 消费者使用自己服务内定义的消息类接收其他服务发出的消息，破坏契约一致性。
- `domain` 或 `application` 中散布 MQ 生产逻辑，缺少统一契约和统一发布规则。

改造完成后，项目应满足：

1. 跨服务 MQ 消息契约统一定义在所属服务的 `api` 模块。
2. 消费者直接依赖消息契约所属服务的 `api` 包，不重复定义外部消息类型。
3. `Event`、`Command`、`DTO` 按语义区分，不混用。
4. `domain` 只保留本服务内部领域模型和领域事件，不作为跨服务 MQ 消息契约暴露。
5. `trigger` 负责接收 MQ 消息，`application` 负责编排用例和调用领域服务，`infrastructure` 负责实际消息发送实现。

---

## 一、核心原则

### 1. MQ 消息是跨服务契约

所有通过 MQ 在服务之间传递的消息，都视为服务间集成契约，和 RPC 接口、HTTP API 入参出参具有同等地位。

禁止出现以下情况：

- 生产者和消费者各自定义一份字段相似但类型不同的消息类。
- 消费者为了接收外部消息，在本服务内复制一个同名或近似同名的消息类。
- 使用生产者 `domain` 模块中的领域对象作为跨服务消息体。
- 将外部服务发来的消息类型直接传入本服务 `domain` 层。

### 2. 跨服务消息契约必须放在 `api` 模块

跨服务 MQ 消息类型统一放在对应服务的 `api` 子模块中。

推荐包结构：

```text
xxx-service-api
└── src/main/java/.../xxx/api
    ├── dto
    ├── event
    └── command
```

其中：

- `api.event`：对外发布的业务事实事件。
- `api.command`：对外暴露的异步命令能力。
- `api.dto`：RPC / HTTP / 查询请求响应 DTO，不作为 MQ 消息的默认命名空间。

### 3. `domain.event` 与 `api.event` 必须区分

允许 `domain` 模块中存在领域事件，但它只能在本服务内部使用。

- `domain.event`：本服务内部领域事件，不允许其他服务依赖。
- `api.event`：跨服务集成事件，用于 MQ 发布和消费。

如果当前项目中存在定义在 `domain.event` 下、但实际用于 MQ 发送或被其他服务消费的事件类，应迁移到 `api.event`。

必要时保留内部领域事件，并在 `application` 层或消息装配器中转换为对外集成事件。

---

## 二、命名准则

### 1. `Event`：表示已经发生的业务事实

当消息表达“某件业务事实已经发生”，使用 `XxxEvent` 命名。

事件由事实发生方定义，放在事实发生服务的 `api.event` 包中。

示例：

```text
TeamSuccessEvent
TeamTimeoutEvent
OrderCreatedEvent
OrderPaidEvent
OrderCancelledEvent
OrderRefundingMarkedEvent
OrderRefundedEvent
InventoryReservedEvent
InventoryConfirmedEvent
InventoryReleasedEvent
FulfillmentShippedEvent
FulfillmentReceivedEvent
```

命名要求：

- 使用完成态、过去式或明确的事实状态。
- 不使用祈使语气。
- 不使用 `Handle`、`Process`、`Consumer`、`Notify` 等消费侧动作命名。
- 不使用 `DTO` 表示业务事件。

推荐：

```text
OrderCancelledEvent
InventoryReservedEvent
TeamSuccessEvent
```

不推荐：

```text
CancelOrderEvent
ReserveInventoryEvent
TeamSuccessDTO
OrderCancelDTO
```

### 2. `Command`：表示要求目标服务执行动作

当消息表达“请求某个服务执行一个动作”，使用 `XxxCommand` 命名。

Command 的定义权归属于命令处理方 / 能力提供方，放在目标服务的 `api.command` 包中。

示例：

```text
ReserveInventoryCommand
ConfirmInventoryCommand
ReleaseInventoryCommand
CancelOrderCommand
MarkOrderRefundingCommand
MarkOrderRefundedCommand
ShipFulfillmentCommand
ReceiveFulfillmentCommand
```

例如：订单服务发送消息要求库存服务预占库存，则：

- 发送方：订单服务。
- 接收方：库存服务。
- 契约定义方：库存服务。
- 消息类位置：`inventory-api` 的 `api.command.ReserveInventoryCommand`。

### 3. `DTO`：只用于普通接口数据传输

`DTO` 仅用于 RPC、HTTP、查询请求、查询响应、应用层入参出参等普通数据传输场景。

示例：

```text
CreateOrderCommandDTO
CancelOrderCommandDTO
QueryOrderRequestDTO
OrderDetailDTO
GoodsResponseDTO
InventoryQueryDTO
```

注意：

- 如果某个类用于 MQ 表达业务事实，应改为 `Event`。
- 如果某个类用于 MQ 表达动作指令，应改为 `Command`。
- 不要仅因为消息是 JSON 传输对象就统一叫 `DTO`。

---

## 三、定义权准则

### 1. Event 的定义权归事件发生方

谁产生业务事实，谁定义事件契约。

示例：

| 事件 | 定义位置 | 消费方 |
|---|---|---|
| `TeamSuccessEvent` | `groupbuy-api/api.event` | order、inventory、notification 等 |
| `OrderPaidEvent` | `order-api/api.event` | fulfillment、groupbuy、inventory 等 |
| `InventoryReservedEvent` | `inventory-api/api.event` | order 等 |

消费者不得在本服务中重复定义外部事件类。

### 2. Command 的定义权归命令处理方

谁负责处理这个动作，谁定义命令契约。

示例：

| 命令 | 定义位置 | 发送方 | 处理方 |
|---|---|---|---|
| `ReserveInventoryCommand` | `inventory-api/api.command` | order | inventory |
| `ConfirmInventoryCommand` | `inventory-api/api.command` | order/groupbuy | inventory |
| `ReleaseInventoryCommand` | `inventory-api/api.command` | order/groupbuy | inventory |
| `CancelOrderCommand` | `order-api/api.command` | payment/groupbuy | order |
| `MarkOrderRefundingCommand` | `order-api/api.command` | refund/payment | order |

发送方应依赖处理方的 `api` 模块，并发送处理方定义的 `Command`。

---

## 四、模块依赖准则

### 1. 允许的依赖方向

允许：

```text
consumer-trigger -> producer-api
consumer-trigger -> consumer-application
consumer-application -> consumer-domain
consumer-infrastructure -> producer-api 或 target-service-api
```

例如订单服务消费拼团成功事件：

```text
order-trigger -> groupbuy-api
order-trigger -> order-application
order-application -> order-domain
```

例如订单服务发送库存预占命令：

```text
order-application -> inventory-api
order-infrastructure -> inventory-api
```

### 2. 禁止的依赖方向

禁止：

```text
consumer-domain -> producer-api
consumer-domain -> producer-domain
consumer-domain -> mq-client
consumer-domain -> infrastructure
producer-api -> producer-domain
producer-api -> infrastructure
```

关键要求：

- `api` 模块必须保持轻量，不依赖 `domain`、`application`、`infrastructure`、`trigger`。
- `domain` 模块不得依赖其他服务的 `api` 模块。
- `domain` 模块不得依赖 MQ 客户端和消息发送实现。
- 外部消息类型不得穿透进本服务 `domain` 层。

---

## 五、分层职责准则

### 1. `api` 模块

负责定义对外契约，包括：

- RPC 接口。
- RPC / HTTP 请求响应 DTO。
- MQ Event。
- MQ Command。
- 对外共享枚举。
- 对外共享常量。

禁止在 `api` 模块中放置：

- 领域服务。
- 聚合根。
- DAO。
- MQ producer 实现。
- MQ consumer 实现。
- Spring Bean 业务实现。

### 2. `trigger` 模块

负责接收外部输入，包括：

- HTTP Controller。
- RPC 实现入口。
- MQ Consumer。

MQ Consumer 职责：

1. 使用契约所属服务 `api` 包中的消息类型作为入参。
2. 做基础日志、幂等标识提取、异常处理。
3. 调用本服务 `application` 层。
4. 不直接调用 DAO。
5. 不直接编写复杂领域逻辑。
6. 不把外部消息对象继续传入 `domain` 层。

### 3. `application` 模块

负责用例编排，包括：

- 事务边界。
- 调用领域服务。
- 调用 ACL / 外部服务。
- 调用消息发布接口。
- 将外部 MQ 消息转换为本服务内部 command / value object。
- 将本服务业务结果转换为对外 MQ Event / Command。

允许 `application` 层使用其他服务 `api` 中的 Event / Command，但不允许将其继续传入 `domain` 层。

### 4. `domain` 模块

负责本服务核心业务规则，包括：

- 聚合根。
- 实体。
- 值对象。
- 领域服务。
- 仓储接口。
- 内部领域事件。

禁止：

- 直接发送 MQ。
- 直接依赖 MQ producer。
- 直接依赖 RocketMQ/Kafka/RabbitMQ 等技术客户端。
- 直接依赖其他服务 `api` 中的 Event / Command。
- 使用外部 MQ 消息类作为领域服务入参。

### 5. `infrastructure` 模块

负责技术实现，包括：

- MQ producer 实现。
- DAO 实现。
- RPC client。
- Redis、DB、缓存实现。
- ACL 实现。

如果当前 MQ 发送代码散布在 `domain` 或 `application`，应优先抽象消息发布接口，并把具体发送实现放到 `infrastructure`。

---

## 六、改造步骤

AI 执行本改造时，必须按以下步骤逐步推进，不要一次性盲目大范围替换。

### 第 1 步：扫描现有 MQ 消息类

在整个项目中查找以下类型：

- 类名包含 `Event`。
- 类名包含 `Command`。
- 类名包含 `Message`。
- 类名包含 `DTO` 且被 MQ producer 或 consumer 使用。
- MQ consumer 的泛型类型、方法参数类型、反序列化目标类型。
- MQ producer 发送的消息对象类型。

记录每个消息类的：

```text
类名
当前模块
当前包路径
生产者位置
消费者位置
Topic
Tag
消息语义：Event / Command / DTO / 不确定
建议目标模块
建议目标包路径
是否需要改名
```

### 第 2 步：判断消息语义

根据使用场景判断消息类型：

- 如果消息表示“已经发生的事实”，归类为 `Event`。
- 如果消息表示“要求目标服务执行动作”，归类为 `Command`。
- 如果消息只用于 RPC / HTTP / 查询入参出参，保留为 `DTO`。
- 如果消息只是技术载体但语义不明确，优先根据 topic、tag、consumer 行为判断。

判断示例：

```text
TeamSuccessEvent -> Event，定义在 groupbuy-api/api.event
OrderCancelledEvent -> Event，定义在 order-api/api.event
ReleaseInventoryConsumer 消费的释放库存消息 -> Command，定义在 inventory-api/api.command/ReleaseInventoryCommand
ConfirmInventoryConsumer 消费的确认库存消息 -> Command，定义在 inventory-api/api.command/ConfirmInventoryCommand
PaymentSuccessConsumer 消费的支付成功消息 -> Event，定义在 payment-api/api.event/PaymentSuccessEvent 或 order-api/api.event/OrderPaidEvent，需根据事实发生方判断
```

### 第 3 步：迁移消息契约到正确 api 包

迁移规则：

- 跨服务 Event 迁移到事件发生服务的 `api.event` 包。
- 跨服务 Command 迁移到命令处理服务的 `api.command` 包。
- 原本定义在 `domain.event` 但用于 MQ 的类，迁移到 `api.event`。
- 原本定义在 consumer 服务中但实际来自其他服务的消息类，删除或废弃，改为依赖外部服务 api。
- 保留字段语义，不随意删字段、改字段名、改字段类型。

如需改名，应同步修改：

- 生产者 import。
- 消费者 import。
- 消息构造代码。
- JSON 反序列化类型。
- 单元测试。
- 文档或 topic/tag 常量。

### 第 4 步：调整消费者

MQ Consumer 必须使用契约所属服务 `api` 包中的消息类型。

示例：

```java
// 正确：订单服务消费拼团服务发布的成团成功事件
import com.github.chenzm77.groupbuy.api.event.TeamSuccessEvent;

public void consume(TeamSuccessEvent event) {
    orderApplicationService.handleTeamSuccess(event);
}
```

禁止：

```java
// 错误：订单服务自己定义一个拼团成功消息
import com.github.chenzm77.order.trigger.mq.event.TeamSuccessEvent;
```

消费者处理流程推荐：

```text
MQ Consumer 接收外部 Event/Command
-> 调用 application service
-> application service 转换为本服务内部用例参数
-> 调用 domain service
```

### 第 5 步：调整生产者

生产者发送消息时，必须使用正确 api 包中的契约类型。

Event 发送：

- 使用本服务 `api.event` 中的 Event。
- 在 `application` 层完成事件装配。
- 通过消息发布接口发送。
- 具体 MQ client 实现在 `infrastructure`。

Command 发送：

- 使用命令处理方 `api.command` 中的 Command。
- 发送方依赖处理方 api。
- 不在发送方自己定义目标服务命令类。

### 第 6 步：清理重复类型

当生产者和消费者都已经使用统一契约后，清理以下类型：

- consumer 服务中重复定义的外部事件类。
- 已迁移到 `api.event` 后遗留在 `domain.event` 的对外事件类。
- 已迁移到 `api.command` 后遗留在 `dto`、`event`、`message` 包中的命令类。
- 不再被引用的旧 MQ 消息类。

清理前必须确认没有引用。

### 第 7 步：调整 Maven 依赖

如果消费者需要使用其他服务的消息契约，应在对应模块中增加对目标服务 `api` 模块的依赖。

优先加在真正使用该消息类型的模块，例如：

- MQ Consumer 所在模块通常是 `trigger`。
- MQ Producer 所在模块可能是 `application` 或 `infrastructure`。

不要为了省事把所有 api 依赖都加到父 pom 或所有模块中。

### 第 8 步：验证编译和依赖边界

改造后必须验证：

- 所有模块编译通过。
- 没有循环依赖。
- `api` 模块没有依赖 `domain`、`application`、`infrastructure`、`trigger`。
- `domain` 模块没有依赖其他服务 `api` 模块。
- MQ producer 和 consumer 使用同一个消息契约类。
- 删除旧类后没有残留 import。

---

## 七、重点改造检查清单

AI 改造时，逐项检查以下内容。

### 1. Consumer 检查

对每个 MQ Consumer 检查：

```text
Consumer 类名
订阅 Topic
订阅 Tag
当前消息入参类型
消息类型定义位置
该消息事实发生方或命令处理方
是否应改为外部 api 包类型
是否存在重复定义
是否需要调整 application service 入参
```

Consumer 类名建议：

```text
TeamSuccessConsumer
TeamTimeoutConsumer
PaymentSuccessConsumer
OrderDelayCancelConsumer
ReserveInventoryConsumer
ConfirmInventoryConsumer
ReleaseInventoryConsumer
```

Consumer 类名可以体现消费的消息，但不要把消费动作伪装成消息契约。

### 2. Producer 检查

对每个 MQ Producer 检查：

```text
发送位置
发送 Topic
发送 Tag
发送对象类型
发送对象定义位置
消息语义 Event / Command
是否使用正确 api 契约
是否存在从 domain event 直接对外发送
是否需要转换为 api.event 或 api.command
```

### 3. Domain 检查

对每个 `domain` 模块检查：

```text
是否存在对外 MQ Event
是否存在 MQ Command
是否直接依赖 MQ producer
是否直接依赖其他服务 api
是否将外部消息对象作为领域服务入参
```

如果存在，按以下规则处理：

- 对外 MQ Event 迁移到 `api.event`。
- MQ Command 迁移到目标服务 `api.command`。
- MQ producer 调用上移到 `application` 或抽象为接口，由 `infrastructure` 实现。
- 外部消息对象在 `application` 层转换为本服务内部命令或值对象。

### 4. API 检查

对每个 `api` 模块检查：

```text
是否已有 event 包
是否已有 command 包
DTO 是否被 MQ 使用
api 是否依赖了不该依赖的内部模块
事件字段是否稳定且可序列化
```

---

## 八、字段设计准则

MQ 消息字段应保持稳定，避免破坏消费者。

推荐每个跨服务 Event 包含：

```text
eventId      消息唯一 ID，用于幂等
occurredAt   事件发生时间
source       事件来源服务，可选
version      消息版本，可选
```

推荐每个 Command 包含：

```text
commandId    命令唯一 ID，用于幂等
requestedAt  命令发起时间
source       命令来源服务，可选
version      消息版本，可选
```

业务字段按实际需要保留。

兼容性要求：

- 不随意删除字段。
- 不随意重命名字段。
- 不随意改变字段类型。
- 新增字段尽量允许为空。
- 枚举新增值时消费者必须有默认处理。
- 重大不兼容变更应新增 `V2` 类型或新 topic/tag。

---

## 九、Topic / Tag 命名准则

Topic 和 Tag 应与消息语义保持一致。

推荐风格：

```text
服务事件 Topic：xxx-event-topic
服务命令 Topic：xxx-command-topic
Tag：消息类去掉 Event / Command 后的业务名
```

示例：

```text
Topic: groupbuy-event-topic
Tag: TeamSuccess
Message: TeamSuccessEvent

Topic: order-event-topic
Tag: OrderCancelled
Message: OrderCancelledEvent

Topic: inventory-command-topic
Tag: ReserveInventory
Message: ReserveInventoryCommand

Topic: inventory-event-topic
Tag: InventoryReserved
Message: InventoryReservedEvent
```

如果项目已有 topic 常量，不要求一次性重命名所有 topic，但必须做到：

- Java 消息类语义与 topic/tag 语义一致。
- Producer 和 Consumer 使用同一组 topic/tag 常量。
- 不出现 `Event` 消息发送到明显表示 `Command` 的 topic，反之亦然。

---

## 十、典型改造示例

### 示例一：拼团成功事件

现状可能存在：

```text
groupbuy-domain/event/TeamSuccessEvent.java
order-trigger/mq/GroupTeamSuccessConsumer.java
order 服务自己定义 TeamSuccessDTO 或类似消息类
```

目标：

```text
groupbuy-api/api.event/TeamSuccessEvent.java
order-trigger 消费 groupbuy-api 中的 TeamSuccessEvent
order-application 将 TeamSuccessEvent 转换为订单内部处理参数
order-domain 不感知 TeamSuccessEvent
```

依赖方向：

```text
order-trigger -> groupbuy-api
order-trigger -> order-application
order-application -> order-domain
```

### 示例二：库存预占命令

现状可能存在：

```text
order-domain/event/ReserveInventoryEvent.java
inventory-trigger/mq/InventoryCommandConsumer.java
inventory 自己定义某个 InventoryDTO 接收
```

目标：

```text
inventory-api/api.command/ReserveInventoryCommand.java
order 服务发送 ReserveInventoryCommand
inventory-trigger 消费 ReserveInventoryCommand
inventory-application 处理库存预占用例
```

依赖方向：

```text
order-application 或 order-infrastructure -> inventory-api
inventory-trigger -> inventory-api
inventory-trigger -> inventory-application
```

### 示例三：订单取消事件

如果订单服务已经取消订单并通知其他服务，使用：

```text
order-api/api.event/OrderCancelledEvent.java
```

如果外部服务要求订单服务取消订单，使用：

```text
order-api/api.command/CancelOrderCommand.java
```

两者不能混用。

---

## 十一、AI 执行时的硬性约束

AI 在执行本项目 MQ 契约统一改造时，必须遵守：

1. 先扫描并列出改造清单，再分服务逐步修改。
2. 不要一次性无脑替换所有 `DTO`、`Event`、`Command` 后缀。
3. 每个消息类必须先判断语义，再决定目标包和命名。
4. 不得让消费者服务继续保留外部消息的重复定义。
5. 不得让 `domain` 模块依赖其他服务的 `api` 模块。
6. 不得让 `api` 模块依赖内部实现模块。
7. 不得改变消息业务字段含义。
8. 不得随意删除字段，除非确认所有生产者和消费者都已同步修改。
9. 修改消息类包路径后，必须同步修复所有 import。
10. 修改消息类名称后，必须同步修复 producer、consumer、测试和文档引用。
11. 每完成一个服务或一组相关消息，必须执行编译或至少检查相关模块编译错误。
12. 如果发现某条消息无法判断是 Event 还是 Command，应暂停该条消息改造，并在改造清单中标记为“待确认”，不要强行改名。

---

## 十二、推荐最终结构

以订单服务为例：

```text
group-buy-market-order
├── group-buy-market-order-api
│   └── src/main/java/com/github/chenzm77/order/api
│       ├── dto
│       ├── event
│       │   ├── OrderCreatedEvent.java
│       │   ├── OrderPaidEvent.java
│       │   ├── OrderCancelledEvent.java
│       │   ├── OrderRefundingMarkedEvent.java
│       │   └── OrderRefundedEvent.java
│       └── command
│           ├── CancelOrderCommand.java
│           ├── MarkOrderRefundingCommand.java
│           └── MarkOrderRefundedCommand.java
├── group-buy-market-order-trigger
│   └── mq
│       ├── TeamSuccessConsumer.java
│       ├── TeamTimeoutConsumer.java
│       ├── PaymentSuccessConsumer.java
│       └── OrderDelayCancelConsumer.java
├── group-buy-market-order-app
│   └── service
├── group-buy-market-order-domain
│   └── order
└── group-buy-market-order-infrastructure
    └── mq
```

以库存服务为例：

```text
group-buy-market-inventory
├── group-buy-market-inventory-api
│   └── src/main/java/com/github/chenzm77/inventory/api
│       ├── event
│       │   ├── InventoryReservedEvent.java
│       │   ├── InventoryConfirmedEvent.java
│       │   └── InventoryReleasedEvent.java
│       └── command
│           ├── ReserveInventoryCommand.java
│           ├── ConfirmInventoryCommand.java
│           └── ReleaseInventoryCommand.java
├── group-buy-market-inventory-trigger
│   └── mq
│       ├── ReserveInventoryConsumer.java
│       ├── ConfirmInventoryConsumer.java
│       └── ReleaseInventoryConsumer.java
├── group-buy-market-inventory-app
├── group-buy-market-inventory-domain
└── group-buy-market-inventory-infrastructure
```

---

## 十三、最终验收标准

改造完成后，应满足以下验收标准：

```text
[ ] 所有跨服务 MQ Event 都定义在事件发生服务的 api.event 包中。
[ ] 所有跨服务 MQ Command 都定义在命令处理服务的 api.command 包中。
[ ] 所有 MQ Consumer 使用契约所属服务 api 包中的消息类型。
[ ] 不存在 consumer 服务自定义外部消息类型的情况。
[ ] 不存在用于跨服务 MQ 的消息类仍定义在 domain 模块的情况。
[ ] domain 模块不依赖其他服务 api。
[ ] domain 模块不直接调用 MQ producer。
[ ] api 模块不依赖 domain、application、infrastructure、trigger。
[ ] Producer 和 Consumer 使用同一消息契约类。
[ ] Event / Command / DTO 命名语义清晰，无明显混用。
[ ] Topic / Tag 与消息类语义一致。
[ ] 项目编译通过。
```

---

## 十四、给 AI 的执行提示词

可以直接将以下提示词喂给 AI：

```text
请根据《MQ 消息契约统一修改准则》对当前 group-buy-market 项目进行 MQ 消息契约统一改造。

改造要求：
1. 先扫描全项目 MQ producer、consumer、Event、Command、Message、DTO 使用情况，整理改造清单。
2. 判断每个 MQ 消息的语义：已发生事实归为 Event，动作指令归为 Command，普通接口数据保留 DTO。
3. Event 迁移到事实发生服务的 api.event 包。
4. Command 迁移到命令处理服务的 api.command 包。
5. Consumer 必须使用契约所属服务 api 包中的消息类型，不得在消费者服务中复制外部消息类。
6. Producer 必须使用正确 api 包中的 Event 或 Command。
7. domain 中不得保留跨服务 MQ 消息契约，不得依赖外部服务 api，不得直接调用 MQ producer。
8. application 层负责外部消息到内部用例参数的转换，以及业务完成后对外 Event/Command 的装配。
9. infrastructure 层负责具体 MQ 发送实现。
10. 每完成一组相关改造后，检查编译错误、import、Maven 依赖和模块边界。
11. 对无法判断语义的消息，不要强行修改，列入待确认清单。

请严格遵守分层依赖和命名规则，避免破坏已有业务字段语义。
```
