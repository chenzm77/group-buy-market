# 履约服务 AI 评审意见

## 总体结论

我认可你的审查判断：当前履约服务的整体能力方向是对的，但入口形态、消息语义、状态联动和分层职责都需要重新调整。

履约服务在当前项目里不应该做成复杂物流系统，它更像是一个轻量的“发货/收货状态管理服务”。复杂度主要来自订单、支付、拼团之间的状态机协作，而不是履约服务自身。

我建议履约服务 v2.0 的定位是：

```text
订单进入待发货后，由订单服务通过 MQ Command 通知履约服务创建履约单；
管理员在履约服务中操作发货、确认到货/收货；
履约服务在状态变化后通过 MQ Event 通知订单服务更新订单状态。
```

因此当前最需要调整的是：

```text
P0：createFulfillment 不应该是 RPC，应改为 MQ Command Consumer。
P0：履约服务应新增对外 Event：FulfillmentShippedEvent、FulfillmentReceivedEvent。
P0：shipFulfillment 作为管理员 RPC 操作可以保留，但完成后必须通知订单服务。
P1：补充“一键到货/确认收货”RPC 能力，并决定是否复用 receiveFulfillment。
P1：订单服务状态机是否引入 ARRIVED 状态需要谨慎评估，当前阶段不建议强行加。
P1：application service 当前直接调用 OrderProvider，按项目统一风格应下沉到 domain service。
P2：退款相关履约状态先不要扩展，等退单/退款服务梳理后再统一设计。
```

---

## 一、履约服务的业务定位

你的判断是对的：当前项目下履约服务不是一个大服务，不需要引入真实物流系统。

它的核心职责可以收敛为三件事：

```text
1. 生成履约单：订单进入待发货后创建履约单。
2. 发货：管理员填写物流信息并确认已发货。
3. 收货：管理员或系统执行一键确认收货。
```

不建议现在引入复杂能力：

```text
物流轨迹订阅
物流公司回调
到达站点
派送中
签收失败
拒收
异常件
```

这些都会显著增加订单状态机复杂度，而你的项目重点复杂度本来就已经在拼团、支付、库存、退款链路上了。

所以履约服务应该保持简单。

---

## 二、createFulfillment 应改为 MQ Command

### 你的意见

订单状态转移到待发货之后，需要创建履约单。状态转移由订单服务完成，所以履约单创建应该由订单服务调用或通知履约服务。

你进一步判断：这个能力更适合作为 `Command`，不是 RPC，也不是 Event。

### 我的看法

我同意。

当前 `IFulfillmentService` 暴露了：

```text
void createFulfillment(CreateFulfillmentCommandDTO request);
```

这意味着订单服务或其他服务通过 RPC 主动调用履约服务创建履约单。

但从业务语义看，这更像一个异步命令：

```text
订单服务：这个订单已经进入 WAIT_SHIP，请履约服务创建履约单。
```

这里不是一个“已发生事实广播给所有人”的事件，也不是管理员同步操作；它是订单服务对履约服务发出的动作指令。

按照我们确认的消息契约规则：

```text
Command 表示要求目标服务执行动作，由命令处理方 / 能力提供方定义。
```

因此：

```text
CreateFulfillmentCommand 应定义在 fulfillment-api/api.command
由 order 服务发送
由 fulfillment-trigger/mq/CreateFulfillmentConsumer 消费
```

### 建议目标结构

```text
group-buy-market-fulfillment-api
└── src/main/java/com/github/chenzm77/fulfillment/api
    ├── command
    │   └── CreateFulfillmentCommand.java
    ├── event
    │   ├── FulfillmentShippedEvent.java
    │   └── FulfillmentReceivedEvent.java
    └── dto
        ├── ShipFulfillmentCommandDTO.java
        ├── ReceiveFulfillmentCommandDTO.java
        ├── QueryFulfillmentRequestDTO.java
        └── FulfillmentDTO.java
```

注意：

- `CreateFulfillmentCommand` 是 MQ Command，不建议继续叫 `CreateFulfillmentCommandDTO`。
- `ShipFulfillmentCommandDTO` 是 RPC 入参 DTO，可以保留 DTO 后缀。
- `ReceiveFulfillmentCommandDTO` 是 RPC 入参 DTO，可以保留 DTO 后缀。

---

## 三、shipFulfillment 作为 RPC 是合理的

### 你的意见

管理员收到履约单后，手动取货、打包、发快递，然后点击“已发货”按钮触发发货接口。所以 `shipFulfillment` 作为 RPC 是合理的。

### 我的看法

我同意。

这是一个典型的后台管理操作：

```text
管理员操作 -> 网关 / 后台系统 -> Dubbo RPC -> fulfillment 服务
```

所以 `shipFulfillment` 保留在 `IFulfillmentService` 中是合理的。

当前接口：

```text
void shipFulfillment(ShipFulfillmentCommandDTO request);
```

可以继续保留。

但当前缺少一个关键动作：

```text
履约服务发货成功后，需要通知订单服务把订单状态改为 SHIPPED。
```

因此 `shipFulfillment` 的目标链路应为：

```text
管理员点击已发货
-> fulfillment RPC shipFulfillment
-> fulfillment domain 将履约单 WAIT_SHIP -> SHIPPED
-> fulfillment application 发布 FulfillmentShippedEvent
-> order 服务消费 FulfillmentShippedEvent
-> order domain 将订单 WAIT_SHIP -> SHIPPED
```

这里 `FulfillmentShippedEvent` 是履约服务产生的业务事实，定义在：

```text
fulfillment-api/api.event/FulfillmentShippedEvent.java
```

订单服务消费者依赖：

```text
group-buy-market-fulfillment-api
```

---

## 四、需要补充“一键到货/确认收货”能力

### 你的意见

当前没有“一键到货”接口，但项目不会引入真实物流系统，所以管理员说到了就是到了，然后做状态转移。

### 我的看法

这个能力应该补。

不过命名上我建议谨慎一点。你说“一键到货”，但订单状态机当前只有：

```text
SHIPPED
RECEIVED
```

没有：

```text
ARRIVED
```

所以如果不引入新订单状态，接口语义更准确地说应该是：

```text
一键确认收货
```

也就是管理员直接把履约单从 `SHIPPED` 改为 `RECEIVED`，再通知订单服务把订单改为 `RECEIVED`。

当前 `IFulfillmentService` 其实已经有：

```text
void receiveFulfillment(ReceiveFulfillmentCommandDTO request);
```

但从你的描述看，这个能力可能没有被明确设计成“管理员一键到货/确认收货”。

建议两种方案二选一：

### 方案一：复用 receiveFulfillment

保留现有 RPC：

```text
receiveFulfillment(ReceiveFulfillmentCommandDTO request)
```

明确它的业务语义为：

```text
管理员一键确认收货 / 到货完成
```

优点：

```text
改动小
不需要新增订单状态
和当前订单状态机匹配
```

目标链路：

```text
管理员点击一键确认收货
-> fulfillment RPC receiveFulfillment
-> fulfillment domain 将履约单 SHIPPED -> RECEIVED
-> fulfillment application 发布 FulfillmentReceivedEvent
-> order 服务消费 FulfillmentReceivedEvent
-> order domain 将订单 SHIPPED -> RECEIVED
```

### 方案二：新增 arrivedFulfillment

新增 RPC：

```text
arriveFulfillment(ArriveFulfillmentCommandDTO request)
```

并引入新状态：

```text
FulfillmentStatus.ARRIVED
OrderStatus.ARRIVED
```

但这会带来额外复杂度：

```text
订单状态机要新增 ARRIVED
订单查询、售后、退款、确认收货逻辑都要理解 ARRIVED
前端展示也要改
后续还要从 ARRIVED -> RECEIVED
```

当前项目不建议这么做。

### 我的建议

采用方案一。

也就是说：

```text
不新增 ARRIVED 状态。
复用 receiveFulfillment 作为管理员一键确认收货能力。
履约服务发布 FulfillmentReceivedEvent。
订单服务消费后改订单为 RECEIVED。
```

这样最符合你当前“履约服务不是大服务”的判断。

---

## 五、履约服务需要作为部分状态流转起点

你说得很关键：

```text
虽然履约单创建是订单服务通知履约服务，
但是履约服务其实是几个状态流转的起点，需要履约服务通知订单服务。
```

我同意。

履约服务和订单服务的关系应该是双向异步协作，但不是双向强耦合 RPC。

推荐链路：

### 1. 订单进入待发货 -> 创建履约单

```text
order 服务状态变更为 WAIT_SHIP
-> 发送 CreateFulfillmentCommand
-> fulfillment 服务消费 Command
-> 创建 FulfillmentOrder，状态 WAIT_SHIP
```

这里是 Command，因为订单服务要求履约服务执行动作。

### 2. 履约已发货 -> 订单已发货

```text
fulfillment 服务履约单 WAIT_SHIP -> SHIPPED
-> 发送 FulfillmentShippedEvent
-> order 服务消费 Event
-> 订单 WAIT_SHIP -> SHIPPED
```

这里是 Event，因为“履约已发货”是履约服务产生的事实。

### 3. 履约已收货 -> 订单已收货

```text
fulfillment 服务履约单 SHIPPED -> RECEIVED
-> 发送 FulfillmentReceivedEvent
-> order 服务消费 Event
-> 订单 SHIPPED -> RECEIVED
```

这里也是 Event。

这三条链路足以支撑当前项目，不需要引入物流系统。

---

## 六、退款相关先不要扩展

你说退款后面再说，我建议这里先不动。

当前 `IFulfillmentService` 有：

```text
void refundFulfillment(RefundFulfillmentCommandDTO request);
```

但退款链路牵涉：

```text
订单状态
支付退款
库存释放/返还
履约是否已发货
履约是否已收货
退货退款还是仅退款
```

如果现在在履约服务里先定 `refundFulfillment`，后续很可能会和退款服务、订单服务重新设计冲突。

所以我的建议：

```text
v2.0 履约服务暂不扩展退款能力。
保留现有 refundFulfillment 可以作为过渡，但不要围绕它新增 MQ 契约。
等 refund 服务整体梳理完成后，再决定履约是否需要处理 RefundFulfillmentCommand 或 FulfillmentRefundedEvent。
```

如果要更干净，可以在 v2.0 文档中标记：

```text
refundFulfillment 暂不作为本阶段重点能力，后续由退款服务设计统一接管。
```

---

## 七、分层职责问题

### 当前问题

`FulfillmentApplicationService` 当前直接调用：

```text
OrderProvider
FulfillmentDomainService
```

其中 `OrderProvider` 是防腐层接口。按照你现在统一的项目规则：

```text
repository 和 acl 调用由 domain service 组织，application service 不直接调用防腐层。
```

所以当前实现需要调整。

### 建议调整

把订单查询和订单状态校验从 application service 下沉到 domain service。

当前逻辑：

```text
FulfillmentApplicationService.createFulfillment
-> orderProvider.getOrderInfo
-> 校验 orderInfo.status == WAIT_SHIP
-> fulfillmentDomainService.create
```

目标逻辑：

```text
FulfillmentApplicationService.createFulfillment
-> fulfillmentDomainService.createByOrder(orderId)
```

`FulfillmentDomainServiceImpl.createByOrder` 内部：

```text
1. 调用 OrderProvider.getOrderInfo(orderId)。
2. 校验订单状态必须是 WAIT_SHIP。
3. 查询是否已有履约单。
4. 不存在则创建履约单。
5. 返回 FulfillmentOrder。
```

application service 只保留：

```text
1. 事务入口。
2. 调 domain service。
3. RPC DTO / MQ Command 到内部参数的转换。
4. 在 ship / receive 成功后发布 Event。
```

---

## 八、MQ 契约建议

采用你已经确认的 Event / Command 分野。

### 1. fulfillment-api/api.command

由履约服务定义，因为命令处理方是履约服务。

```text
CreateFulfillmentCommand
```

字段建议：

```text
commandId
orderId
requestedAt
```

可选：

```text
source
```

是否需要 `userId`、`addressId`？

我建议 v2.0 暂时不放，原因是履约服务可以通过 `OrderProvider` 查订单详情，避免订单服务在 Command 中塞太多冗余字段。

如果后续要减少 RPC 查询，也可以在 Command 中补充订单快照：

```text
userId
addressId
addressSnapshot
```

但这属于性能/解耦优化，不是当前必须。

### 2. fulfillment-api/api.event

由履约服务定义，因为事实发生方是履约服务。

```text
FulfillmentShippedEvent
FulfillmentReceivedEvent
```

`FulfillmentShippedEvent` 字段建议：

```text
eventId
orderId
logisticsCompany
logisticsNo
occurredAt
```

`FulfillmentReceivedEvent` 字段建议：

```text
eventId
orderId
occurredAt
```

消费者：

```text
order 服务
```

订单服务不得自己定义履约发货/收货消息类型，必须依赖：

```text
group-buy-market-fulfillment-api
```

### 3. RPC DTO 保留在 api.dto

以下作为 RPC DTO 可以保留：

```text
ShipFulfillmentCommandDTO
ReceiveFulfillmentCommandDTO
QueryFulfillmentRequestDTO
FulfillmentDTO
```

`CreateFulfillmentCommandDTO` 建议删除或废弃，因为创建履约单不再通过 RPC。

`RefundFulfillmentCommandDTO` 暂时保留或废弃待退款服务设计统一确定。

---

## 九、订单状态机是否新增“到货”状态

你的担心是对的：如果引入“一键到货”，是否需要改订单服务，新增“到货但未收货”的状态？

我的建议：当前不要新增。

原因：

```text
1. 当前项目没有真实物流系统，不存在自动物流到站/签收回调。
2. 管理员点击一键到货，本质上就是人工确认收货完成。
3. 订单状态机已经有 SHIPPED 和 RECEIVED，足够表达当前业务。
4. 新增 ARRIVED 会让订单、退款、售后、前端展示全部多一个中间态。
5. 该中间态在当前业务里没有独立价值。
```

所以建议：

```text
不新增 OrderStatus.ARRIVED。
不新增 FulfillmentStatus.ARRIVED。
将“一键到货”命名或解释为“一键确认收货”。
履约单 SHIPPED -> RECEIVED。
订单 SHIPPED -> RECEIVED。
```

如果后续真的接入物流系统，再引入：

```text
IN_TRANSIT
ARRIVED
SIGNED
```

现在不做。

---

## 十、当前代码中的具体问题

### 1. createFulfillment 暴露为 RPC 不合适

当前：

```text
IFulfillmentService.createFulfillment(CreateFulfillmentCommandDTO request)
```

建议：

```text
删除或废弃该 RPC
改为 fulfillment-trigger/mq/CreateFulfillmentConsumer
消费 fulfillment-api/api.command.CreateFulfillmentCommand
```

### 2. receiveFulfillment 已存在，但语义需要明确

当前已经有：

```text
IFulfillmentService.receiveFulfillment(ReceiveFulfillmentCommandDTO request)
```

建议保留，并明确为：

```text
管理员一键确认收货接口
```

成功后发布：

```text
FulfillmentReceivedEvent
```

### 3. shipFulfillment 成功后没有通知订单服务

当前：

```text
FulfillmentApplicationService.shipFulfillment
-> fulfillmentDomainService.ship
```

缺少：

```text
发布 FulfillmentShippedEvent
```

### 4. receiveFulfillment 成功后没有通知订单服务

当前：

```text
FulfillmentApplicationService.receiveFulfillment
-> fulfillmentDomainService.receive
```

缺少：

```text
发布 FulfillmentReceivedEvent
```

### 5. application service 直接调用 OrderProvider

当前：

```text
FulfillmentApplicationService
@Resource OrderProvider orderProvider
```

建议移除，下沉到 `FulfillmentDomainServiceImpl`。

### 6. 履约状态有 CANCELED 但聚合没有 cancel 行为

当前常量中有：

```text
CANCELED
```

聚合里没有明确 `cancel()` 方法。

这不一定是 v2.0 必改，但说明退款/取消链路还没梳理完整。建议等退款服务设计时一起处理。

---

## 十一、推荐落地顺序

### 第一阶段：确认履约服务边界

```text
1. createFulfillment 从 RPC 改为 MQ Command Consumer。
2. shipFulfillment 保留 RPC。
3. receiveFulfillment 保留 RPC，并定义为管理员一键确认收货。
4. refundFulfillment 暂不扩展，等待退款服务设计。
```

### 第二阶段：定义 MQ 契约

```text
1. fulfillment-api/api.command/CreateFulfillmentCommand。
2. fulfillment-api/api.event/FulfillmentShippedEvent。
3. fulfillment-api/api.event/FulfillmentReceivedEvent。
4. order 服务后续依赖 fulfillment-api 消费 shipped/received 事件。
```

### 第三阶段：改造 trigger

```text
1. 新增 fulfillment-trigger/mq/CreateFulfillmentConsumer。
2. Consumer 接收 CreateFulfillmentCommand。
3. Consumer 调 FulfillmentApplicationService.createFulfillmentByCommand。
4. IFulfillmentService 删除或废弃 createFulfillment RPC。
```

### 第四阶段：改造 application / domain

```text
1. OrderProvider 从 FulfillmentApplicationService 移除。
2. OrderProvider 注入 FulfillmentDomainServiceImpl。
3. createByOrder 在 domain service 内完成订单查询、状态校验、履约单创建。
4. ship / receive 返回履约单或状态变更结果。
5. application 在 ship / receive 成功后发布 Event。
```

### 第五阶段：订单服务联动

```text
1. order 服务发送 CreateFulfillmentCommand。
2. order 服务消费 FulfillmentShippedEvent，将订单改为 SHIPPED。
3. order 服务消费 FulfillmentReceivedEvent，将订单改为 RECEIVED。
4. 不引入 ARRIVED 状态。
```

---

## 十二、最终建议

履约服务 v2.0 不需要做大，只要围绕以下三条链路整理清楚即可：

```text
订单 WAIT_SHIP -> CreateFulfillmentCommand -> 履约单 WAIT_SHIP
管理员发货 -> FulfillmentShippedEvent -> 订单 SHIPPED
管理员一键确认收货 -> FulfillmentReceivedEvent -> 订单 RECEIVED
```

其中：

```text
CreateFulfillmentCommand 是 MQ Command，定义在 fulfillment-api/api.command。
FulfillmentShippedEvent / FulfillmentReceivedEvent 是 MQ Event，定义在 fulfillment-api/api.event。
shipFulfillment / receiveFulfillment 是管理员 RPC 能力，保留在 IFulfillmentService。
createFulfillment 不应再作为 RPC 暴露。
不建议新增 ARRIVED 状态。
退款相关暂缓，等退款服务整体梳理后再统一设计。
```

这套方案改动不算大，但能把履约服务在整个订单链路中的角色理顺，也能作为继支付服务之后的第二个 MQ 契约统一试点。
