# Fulfillment v2.0 + Order 小增量 Coding 文档

## 一、改造背景

履约服务当前能力已经覆盖：

- 创建履约单；
- 发货；
- 收货；
- 退款履约；
- 查询履约单。

但当前设计和实际业务预期不完全一致：

1. `createFulfillment` 当前作为 RPC 暴露，但履约单创建本质上是订单服务对履约服务发出的异步动作指令，更适合 MQ Command。
2. `shipFulfillment` 是管理员操作，作为 RPC 合理，但发货成功后需要通知订单服务推进订单状态。
3. 当前缺少明确的“已到货”能力。
4. 最新业务定义中，状态语义应调整为：
   - `SHIPPED`：运输中；
   - `ARRIVED`：已到货；
   - `RECEIVED`：已收货。
5. 发货、到货是管理员行为；收货是用户行为。
6. 订单服务当前只有 `SHIPPED`、`RECEIVED`，没有 `ARRIVED`，需要做一个小增量。
7. 履约服务需要采用 `Event` / `Command` 消息契约分野。

本次目标不是重做履约系统，也不是引入真实物流系统，而是在现有轻量履约服务基础上，补齐状态链路和 MQ 契约。

---

## 二、统一业务状态语义

### 1. 履约状态

履约服务状态目标：

```text
WAIT_SHIP   待发货
SHIPPED     运输中，管理员已发货
ARRIVED     已到货，管理员确认货已到
RECEIVED    已收货，用户确认收货
CANCELED    已取消，后续退款/取消链路统一时再完善
REFUNDED    已退款，后续退款/取消链路统一时再完善
```

履约状态流转：

```text
WAIT_SHIP -> SHIPPED -> ARRIVED -> RECEIVED
```

其中：

```text
WAIT_SHIP -> SHIPPED：管理员点击已发货
SHIPPED -> ARRIVED：管理员点击已到货
ARRIVED -> RECEIVED：用户点击确认收货
```

### 2. 订单状态

订单服务需要新增状态：

```text
ARRIVED 已到货
```

订单状态流转补充为：

```text
WAIT_SHIP -> SHIPPED -> ARRIVED -> RECEIVED
```

其中：

```text
WAIT_SHIP -> SHIPPED：由履约服务发布 FulfillmentShippedEvent 后，订单服务消费推进。
SHIPPED -> ARRIVED：由履约服务发布 FulfillmentArrivedEvent 后，订单服务消费推进。
ARRIVED -> RECEIVED：用户确认收货后订单服务 RPC/API 推进，同时通知履约服务完成收货。
```

注意：

- `SHIPPED` 不再表示“已发货完成态”，而是运输中。
- `ARRIVED` 是新增中间态。
- `RECEIVED` 是用户确认收货后的终态之一。

---

## 三、Event / Command 消息契约规则

本次改造采用以下规则：

```text
Event：已经发生的业务事实，由事实发生方定义。
Command：要求目标服务执行动作，由命令处理方 / 能力提供方定义。
DTO：RPC / HTTP / 查询入参出参，不作为 MQ 消息默认命名。
```

套用到本次履约链路：

### 1. 创建履约单

```text
消息：CreateFulfillmentCommand
语义：订单服务要求履约服务创建履约单
类型：Command
定义方：fulfillment 服务，因为履约服务是命令处理方
位置：fulfillment-api/api.command
发送方：order 服务
消费方：fulfillment 服务
```

### 2. 履约已发货

```text
消息：FulfillmentShippedEvent
语义：履约服务已经发货，货物进入运输中
类型：Event
定义方：fulfillment 服务，因为事实发生方是履约服务
位置：fulfillment-api/api.event
发送方：fulfillment 服务
消费方：order 服务
```

### 3. 履约已到货

```text
消息：FulfillmentArrivedEvent
语义：履约服务确认货物已到货
类型：Event
定义方：fulfillment 服务
位置：fulfillment-api/api.event
发送方：fulfillment 服务
消费方：order 服务
```

### 4. 用户确认收货后通知履约服务

这里有两种可选方式。

推荐本次采用 MQ Command：

```text
消息：ReceiveFulfillmentCommand
语义：订单服务要求履约服务将履约单标记为已收货
类型：Command
定义方：fulfillment 服务，因为履约服务是命令处理方
位置：fulfillment-api/api.command
发送方：order 服务
消费方：fulfillment 服务
```

原因：

- 用户确认收货的入口在订单服务更自然；
- 订单服务先完成订单状态 `ARRIVED -> RECEIVED`；
- 再发送命令让履约服务同步为 `RECEIVED`；
- 这保持了“用户收货是订单侧行为，履约单收货是履约侧结果”的边界。

如果当前项目暂时没有面向用户的订单确认收货接口，也可以先保留履约服务 RPC `receiveFulfillment` 作为过渡，但最终推荐走订单服务入口。

---

## 四、履约服务目标 API 结构

### 1. fulfillment-api 新增 command 包

目标路径：

```text
group-buy-market-fulfillment-api
└── src/main/java/com/github/chenzm77/fulfillment/api/command
    ├── CreateFulfillmentCommand.java
    └── ReceiveFulfillmentCommand.java
```

#### CreateFulfillmentCommand 字段建议

```text
commandId    命令唯一 ID，用于幂等
orderId      订单 ID
requestedAt  命令发起时间
```

可选字段：

```text
source       来源服务，可选
```

不建议第一版塞太多订单快照。履约服务可通过 `OrderProvider` 查询订单详情。

#### ReceiveFulfillmentCommand 字段建议

```text
commandId
orderId
requestedAt
```

### 2. fulfillment-api 新增 event 包

目标路径：

```text
group-buy-market-fulfillment-api
└── src/main/java/com/github/chenzm77/fulfillment/api/event
    ├── FulfillmentShippedEvent.java
    └── FulfillmentArrivedEvent.java
```

#### FulfillmentShippedEvent 字段建议

```text
eventId
orderId
logisticsCompany
logisticsNo
occurredAt
```

#### FulfillmentArrivedEvent 字段建议

```text
eventId
orderId
occurredAt
```

### 3. fulfillment-api dto 包调整

保留 RPC DTO：

```text
ShipFulfillmentCommandDTO.java
ArriveFulfillmentCommandDTO.java
QueryFulfillmentRequestDTO.java
FulfillmentDTO.java
```

建议新增：

```text
ArriveFulfillmentCommandDTO.java
```

建议废弃或删除：

```text
CreateFulfillmentCommandDTO.java
```

因为创建履约单不再通过 RPC。

`ReceiveFulfillmentCommandDTO` 是否保留取决于最终入口：

- 如果用户确认收货入口放在订单服务，则 fulfillment RPC `receiveFulfillment` 可废弃，`ReceiveFulfillmentCommandDTO` 可删除或标记废弃。
- 如果短期仍保留履约服务 RPC 确认收货，则可继续保留。

本次推荐：**用户确认收货入口放在订单服务，履约服务通过 MQ Command 接收 `ReceiveFulfillmentCommand`。**

---

## 五、履约 RPC 契约调整

当前 `IFulfillmentService`：

```text
void createFulfillment(CreateFulfillmentCommandDTO request);
void shipFulfillment(ShipFulfillmentCommandDTO request);
void receiveFulfillment(ReceiveFulfillmentCommandDTO request);
void refundFulfillment(RefundFulfillmentCommandDTO request);
FulfillmentDTO queryFulfillment(QueryFulfillmentRequestDTO request);
```

目标建议：

```text
void shipFulfillment(ShipFulfillmentCommandDTO request);
void arriveFulfillment(ArriveFulfillmentCommandDTO request);
FulfillmentDTO queryFulfillment(QueryFulfillmentRequestDTO request);
```

过渡期可保留但标记废弃：

```text
@Deprecated void createFulfillment(CreateFulfillmentCommandDTO request);
@Deprecated void receiveFulfillment(ReceiveFulfillmentCommandDTO request);
@Deprecated void refundFulfillment(RefundFulfillmentCommandDTO request);
```

说明：

- `createFulfillment` 改为 MQ Command，不再作为主要 RPC。
- `shipFulfillment` 是管理员发货 RPC，保留。
- `arriveFulfillment` 是管理员确认到货 RPC，新增。
- `receiveFulfillment` 用户确认收货不建议放在履约服务 RPC，推荐通过订单服务入口，再由订单服务发 `ReceiveFulfillmentCommand` 给履约服务。
- `refundFulfillment` 等退款服务梳理后再定，不作为本次重点。

---

## 六、履约 domain 改造

### 1. FulfillmentStatus 新增 ARRIVED

在：

```text
group-buy-market-fulfillment-types/src/main/java/com/github/chenzm77/fulfillment/types/common/Constants.java
```

新增：

```text
public static final String ARRIVED = "ARRIVED";
```

### 2. FulfillmentOrder 状态方法调整

当前：

```text
WAIT_SHIP -> SHIPPED -> RECEIVED
```

目标：

```text
WAIT_SHIP -> SHIPPED -> ARRIVED -> RECEIVED
```

需要调整聚合方法：

```text
ship(logisticsCompany, logisticsNo)
  前置状态：WAIT_SHIP
  后置状态：SHIPPED

arrive()
  前置状态：SHIPPED
  后置状态：ARRIVED

receive()
  前置状态：ARRIVED
  后置状态：RECEIVED
```

注意：

- `receive()` 不再允许从 `SHIPPED` 直接到 `RECEIVED`。
- 如需兼容旧数据，可以在短期补兼容逻辑，但新状态机应严格使用 `ARRIVED -> RECEIVED`。

### 3. FulfillmentDomainService 新增 arrive

目标方法：

```text
FulfillmentOrder createByOrder(Long orderId);
FulfillmentOrder ship(Long orderId, String logisticsCompany, String logisticsNo);
FulfillmentOrder arrive(Long orderId);
FulfillmentOrder receive(Long orderId);
FulfillmentOrder get(Long orderId);
```

`createByOrder` 内部负责：

```text
1. 调用 OrderProvider 查询订单。
2. 校验订单状态为 WAIT_SHIP。
3. 校验/获取 userId、address 信息。
4. 幂等查询 fulfillmentOrder 是否已存在。
5. 不存在则创建履约单。
```

### 4. application service 不直接调用 OrderProvider

如果当前 `FulfillmentApplicationService` 注入了 `OrderProvider`，应移除。

目标：

```text
FulfillmentApplicationService
-> FulfillmentDomainService
-> OrderProvider / FulfillmentOrderRepository
```

---

## 七、履约 trigger 改造

### 1. 新增 CreateFulfillmentConsumer

位置：

```text
group-buy-market-fulfillment-trigger/src/main/java/com/github/chenzm77/fulfillment/trigger/mq/CreateFulfillmentConsumer.java
```

消费：

```text
fulfillment-api/api.command.CreateFulfillmentCommand
```

职责：

```text
1. 接收订单服务发送的 CreateFulfillmentCommand。
2. 调用 FulfillmentApplicationService.createFulfillment(command)。
3. 保证按 commandId 或 orderId 幂等。
4. 不写复杂业务逻辑。
```

### 2. 新增 ReceiveFulfillmentConsumer

位置：

```text
group-buy-market-fulfillment-trigger/src/main/java/com/github/chenzm77/fulfillment/trigger/mq/ReceiveFulfillmentConsumer.java
```

消费：

```text
fulfillment-api/api.command.ReceiveFulfillmentCommand
```

职责：

```text
1. 接收订单服务发送的 ReceiveFulfillmentCommand。
2. 调用 FulfillmentApplicationService.receiveFulfillment(command)。
3. 将履约单 ARRIVED -> RECEIVED。
4. 保证幂等。
```

### 3. RPC 实现调整

`FulfillmentServiceRpc`：

```text
shipFulfillment -> 调 app.shipFulfillment -> 发布 FulfillmentShippedEvent
arriveFulfillment -> 调 app.arriveFulfillment -> 发布 FulfillmentArrivedEvent
queryFulfillment -> 查询履约单
```

过渡 RPC 方法如果保留，则加 `@Deprecated` 并调用新逻辑或直接不推荐使用。

---

## 八、履约消息发布

### 1. shipFulfillment 发布 FulfillmentShippedEvent

链路：

```text
管理员点击发货
-> IFulfillmentService.shipFulfillment
-> FulfillmentApplicationService.shipFulfillment
-> FulfillmentDomainService.ship
-> 发布 FulfillmentShippedEvent
-> order 服务消费
-> 订单 WAIT_SHIP -> SHIPPED
```

### 2. arriveFulfillment 发布 FulfillmentArrivedEvent

链路：

```text
管理员点击已到货
-> IFulfillmentService.arriveFulfillment
-> FulfillmentApplicationService.arriveFulfillment
-> FulfillmentDomainService.arrive
-> 发布 FulfillmentArrivedEvent
-> order 服务消费
-> 订单 SHIPPED -> ARRIVED
```

### 3. receiveFulfillment 不建议再发布 Event

用户确认收货的推荐主入口在订单服务。

链路：

```text
用户点击确认收货
-> order 服务 RPC/API
-> 订单 ARRIVED -> RECEIVED
-> order 服务发送 ReceiveFulfillmentCommand
-> fulfillment 服务消费
-> 履约单 ARRIVED -> RECEIVED
```

这里不建议履约服务再发布 `FulfillmentReceivedEvent`，否则容易形成循环：

```text
order 收货 -> command fulfillment -> fulfillment received event -> order received
```

如果后续确实需要其他服务感知履约已收货，再考虑增加 `FulfillmentReceivedEvent`，但本次不做。

---

## 九、订单服务小增量

本次订单服务不是大改，是围绕履约新状态做小增加。

### 1. OrderStatus 新增 ARRIVED

位置：

```text
group-buy-market-order-types/src/main/java/com/github/chenzm77/order/types/common/Constants.java
```

新增：

```text
public static final String ARRIVED = "ARRIVED";
```

目标状态链路：

```text
WAIT_SHIP -> SHIPPED -> ARRIVED -> RECEIVED
```

### 2. Order 聚合新增 markArrived

位置：

```text
group-buy-market-order-domain/src/main/java/com/github/chenzm77/order/domain/order/model/aggregate/Order.java
```

新增方法：

```text
markArrived()
  前置状态：SHIPPED
  后置状态：ARRIVED
```

调整：

```text
markReceived()
  原前置状态：SHIPPED
  新前置状态：ARRIVED
  后置状态：RECEIVED
```

### 3. OrderDomainService 新增 markArrived

接口新增：

```text
void markArrived(Long orderId);
```

实现新增：

```text
cas(orderId, Constants.OrderStatus.SHIPPED, Constants.OrderStatus.ARRIVED);
```

调整 `markReceived`：

```text
cas(orderId, Constants.OrderStatus.ARRIVED, Constants.OrderStatus.RECEIVED);
```

### 4. 订单服务新增消费 FulfillmentArrivedEvent

新增 consumer：

```text
group-buy-market-order-trigger/src/main/java/com/github/chenzm77/order/trigger/mq/FulfillmentArrivedConsumer.java
```

消费类型：

```text
com.github.chenzm77.fulfillment.api.event.FulfillmentArrivedEvent
```

处理：

```text
orderApplicationService.markArrived(event.getOrderId())
```

如果当前已有 `FulfillmentShippedConsumer`，保留并确保它消费：

```text
com.github.chenzm77.fulfillment.api.event.FulfillmentShippedEvent
```

### 5. 订单服务新增确认收货入口

因为收货是用户行为，建议订单服务提供确认收货能力。

如果当前 `IOrderService` 已有可复用的 id command 方法，可复用；否则新增：

```text
void receiveOrder(IdCommandDTO request);
```

应用服务逻辑：

```text
1. 获取当前 RPC 用户 userId。
2. 查询订单。
3. 校验订单归属用户。
4. 将订单 ARRIVED -> RECEIVED。
5. 发送 ReceiveFulfillmentCommand 给履约服务。
```

注意：

- 订单服务作为用户收货入口。
- 履约服务只接收 `ReceiveFulfillmentCommand` 同步履约单状态。
- `ReceiveFulfillmentCommand` 定义在 fulfillment-api/api.command，因为处理方是 fulfillment。

### 6. 订单服务发送 CreateFulfillmentCommand

订单进入 `WAIT_SHIP` 后，应发送：

```text
CreateFulfillmentCommand
```

触发场景包括：

```text
普通订单支付成功：CREATED -> WAIT_SHIP
拼团订单成团成功：WAIT_GROUP -> WAIT_SHIP
```

如果当前订单服务已有旧 topic `FULFILLMENT_CREATE` 或类似生产逻辑，应改为使用：

```text
fulfillment-api/api.command.CreateFulfillmentCommand
```

### 7. 订单服务发送 ReceiveFulfillmentCommand

用户确认收货后发送：

```text
fulfillment-api/api.command.ReceiveFulfillmentCommand
```

由履约服务消费，将履约单改为 `RECEIVED`。

---

## 十、Topic 建议

如果项目当前已有 topic 常量，可以先沿用，但语义要统一。

建议最终 topic：

```text
fulfillment.command.topic
fulfillment.event.topic
```

推荐 tag：

```text
CreateFulfillment
ReceiveFulfillment
FulfillmentShipped
FulfillmentArrived
```

映射：

```text
Topic: fulfillment.command.topic
Tag: CreateFulfillment
Message: CreateFulfillmentCommand

Topic: fulfillment.command.topic
Tag: ReceiveFulfillment
Message: ReceiveFulfillmentCommand

Topic: fulfillment.event.topic
Tag: FulfillmentShipped
Message: FulfillmentShippedEvent

Topic: fulfillment.event.topic
Tag: FulfillmentArrived
Message: FulfillmentArrivedEvent
```

如果当前项目使用单独行为 topic，例如：

```text
fulfillment.create
```

也可以过渡保留，但类名和消息契约必须先统一。

---

## 十一、推荐实施顺序

### 阶段一：履约 api 契约

```text
1. fulfillment-api 新增 api.command.CreateFulfillmentCommand。
2. fulfillment-api 新增 api.command.ReceiveFulfillmentCommand。
3. fulfillment-api 新增 api.event.FulfillmentShippedEvent。
4. fulfillment-api 新增 api.event.FulfillmentArrivedEvent。
5. fulfillment-api 新增 dto.ArriveFulfillmentCommandDTO。
6. IFulfillmentService 新增 arriveFulfillment。
7. createFulfillment RPC 标记废弃或删除。
8. receiveFulfillment RPC 标记废弃或删除，除非需要过渡。
```

### 阶段二：履约状态机

```text
1. FulfillmentStatus 新增 ARRIVED。
2. FulfillmentOrder 新增 arrive()。
3. FulfillmentOrder.receive() 前置状态改为 ARRIVED。
4. FulfillmentDomainService 新增 arrive。
5. FulfillmentDomainService 新增 createByOrder。
6. OrderProvider 调用下沉到 FulfillmentDomainServiceImpl。
```

### 阶段三：履约 trigger 和消息发布

```text
1. 新增 CreateFulfillmentConsumer。
2. 新增 ReceiveFulfillmentConsumer。
3. shipFulfillment 成功后发布 FulfillmentShippedEvent。
4. arriveFulfillment 成功后发布 FulfillmentArrivedEvent。
5. receive command 消费后只更新履约状态，不再反向发收货事件。
```

### 阶段四：订单状态机小增量

```text
1. OrderStatus 新增 ARRIVED。
2. Order 聚合新增 markArrived。
3. Order.markReceived 前置状态改为 ARRIVED。
4. OrderDomainService 新增 markArrived。
5. OrderDomainServiceImpl 实现 markArrived。
6. OrderDomainServiceImpl.markReceived 改为 ARRIVED -> RECEIVED。
```

### 阶段五：订单履约联动

```text
1. 订单服务消费 FulfillmentShippedEvent，WAIT_SHIP -> SHIPPED。
2. 订单服务新增消费 FulfillmentArrivedEvent，SHIPPED -> ARRIVED。
3. 订单服务在普通订单支付成功进入 WAIT_SHIP 后发送 CreateFulfillmentCommand。
4. 订单服务在拼团订单成团成功进入 WAIT_SHIP 后发送 CreateFulfillmentCommand。
5. 订单服务新增用户确认收货入口，ARRIVED -> RECEIVED。
6. 用户确认收货成功后发送 ReceiveFulfillmentCommand 给履约服务。
```

---

## 十二、幂等要求

### 1. CreateFulfillmentCommand 幂等

履约服务消费创建命令时：

```text
以 orderId 查询履约单。
如果已存在，直接返回成功。
如果不存在，再创建。
```

### 2. FulfillmentShippedEvent 幂等

订单服务消费发货事件时：

```text
订单 WAIT_SHIP -> SHIPPED 成功即可。
如果订单已是 SHIPPED / ARRIVED / RECEIVED，可视为幂等成功。
其他状态记录异常日志。
```

### 3. FulfillmentArrivedEvent 幂等

订单服务消费到货事件时：

```text
订单 SHIPPED -> ARRIVED 成功即可。
如果订单已是 ARRIVED / RECEIVED，可视为幂等成功。
其他状态记录异常日志。
```

### 4. ReceiveFulfillmentCommand 幂等

履约服务消费收货命令时：

```text
履约单 ARRIVED -> RECEIVED 成功即可。
如果履约单已是 RECEIVED，可视为幂等成功。
其他状态记录异常日志或抛业务异常。
```

---

## 十三、不在本次处理的事项

本次不要扩大范围到以下事项：

```text
1. 不引入真实物流系统。
2. 不设计物流轨迹。
3. 不设计拒收、退货物流、异常件。
4. 不重构退款服务。
5. 不新增 FulfillmentRefundedEvent。
6. 不新增 OrderRefundedEvent 之外的退款消息。
7. 不全量重构订单服务，只做 ARRIVED 状态和履约联动的小增量。
```

---

## 十四、最终验收标准

```text
[ ] fulfillment-api 存在 command.CreateFulfillmentCommand。
[ ] fulfillment-api 存在 command.ReceiveFulfillmentCommand。
[ ] fulfillment-api 存在 event.FulfillmentShippedEvent。
[ ] fulfillment-api 存在 event.FulfillmentArrivedEvent。
[ ] fulfillment-api 存在 dto.ArriveFulfillmentCommandDTO。
[ ] IFulfillmentService 暴露 arriveFulfillment。
[ ] createFulfillment 不再作为主要 RPC 入口。
[ ] FulfillmentStatus 新增 ARRIVED。
[ ] FulfillmentOrder 状态流转为 WAIT_SHIP -> SHIPPED -> ARRIVED -> RECEIVED。
[ ] fulfillment-trigger 存在 CreateFulfillmentConsumer。
[ ] fulfillment-trigger 存在 ReceiveFulfillmentConsumer。
[ ] shipFulfillment 成功后发布 FulfillmentShippedEvent。
[ ] arriveFulfillment 成功后发布 FulfillmentArrivedEvent。
[ ] OrderStatus 新增 ARRIVED。
[ ] Order 聚合存在 markArrived。
[ ] Order.markReceived 前置状态改为 ARRIVED。
[ ] OrderDomainService 存在 markArrived。
[ ] order 服务消费 FulfillmentShippedEvent。
[ ] order 服务消费 FulfillmentArrivedEvent。
[ ] order 服务用户确认收货后发送 ReceiveFulfillmentCommand。
[ ] order 服务进入 WAIT_SHIP 后发送 CreateFulfillmentCommand。
[ ] 两个服务编译通过。
```

---

## 十五、给 AI 的执行提示词

可以直接将以下提示词喂给 AI 执行本次双服务小改造：

```text
请根据《Fulfillment v2.0 + Order 小增量 Coding 文档》改造 group-buy-market-fulfillment 和 group-buy-market-order 两个服务。

核心业务定义：
1. SHIPPED 表示运输中。
2. ARRIVED 表示已到货。
3. RECEIVED 表示已收货。
4. 发货和到货是管理员行为，由履约服务 RPC 触发。
5. 收货是用户行为，由订单服务入口触发。

消息契约规则：
1. Event 表示已经发生的业务事实，由事实发生方定义。
2. Command 表示要求目标服务执行动作，由命令处理方定义。
3. DTO 只用于 RPC/查询入参出参。

履约服务改造：
1. fulfillment-api 新增 api.command.CreateFulfillmentCommand。
2. fulfillment-api 新增 api.command.ReceiveFulfillmentCommand。
3. fulfillment-api 新增 api.event.FulfillmentShippedEvent。
4. fulfillment-api 新增 api.event.FulfillmentArrivedEvent。
5. fulfillment-api 新增 dto.ArriveFulfillmentCommandDTO。
6. IFulfillmentService 新增 arriveFulfillment。
7. createFulfillment 从主要 RPC 改为 MQ Command Consumer：CreateFulfillmentConsumer。
8. 新增 ReceiveFulfillmentConsumer，消费 ReceiveFulfillmentCommand。
9. FulfillmentStatus 新增 ARRIVED。
10. FulfillmentOrder 状态流转改为 WAIT_SHIP -> SHIPPED -> ARRIVED -> RECEIVED。
11. shipFulfillment 成功后发布 FulfillmentShippedEvent。
12. arriveFulfillment 成功后发布 FulfillmentArrivedEvent。
13. 用户收货由订单服务发 ReceiveFulfillmentCommand 给履约服务，履约服务消费后改履约单为 RECEIVED，不要再反向发布收货事件。

订单服务小增量：
1. OrderStatus 新增 ARRIVED。
2. Order 聚合新增 markArrived，状态流转 SHIPPED -> ARRIVED。
3. Order.markReceived 改为 ARRIVED -> RECEIVED。
4. OrderDomainService 新增 markArrived。
5. OrderDomainServiceImpl 实现 markArrived，并将 markReceived 改为 ARRIVED -> RECEIVED。
6. 新增或调整消费者：消费 fulfillment-api/api.event.FulfillmentShippedEvent，将订单 WAIT_SHIP -> SHIPPED。
7. 新增消费者：消费 fulfillment-api/api.event.FulfillmentArrivedEvent，将订单 SHIPPED -> ARRIVED。
8. 订单进入 WAIT_SHIP 后发送 fulfillment-api/api.command.CreateFulfillmentCommand。
9. 用户确认收货入口在订单服务，订单 ARRIVED -> RECEIVED 后发送 fulfillment-api/api.command.ReceiveFulfillmentCommand。

范围限制：
1. 不引入真实物流系统。
2. 不处理物流轨迹。
3. 不设计拒收、异常件、退货物流。
4. 不扩展退款服务。
5. 不做订单服务大重构，只做 ARRIVED 状态和履约联动小增量。
6. 每完成一组修改后检查 import、Maven 依赖和编译错误。
```
