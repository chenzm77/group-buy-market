# 退款服务 AI 评审意见

## 总体结论

我认可你的整体判断：退款服务本身不应该做复杂，它和履约服务类似，核心主权就是一张退款单表和退款单状态流转。真正复杂的是退款流程会牵动订单、支付、库存、拼团、履约这些服务之间的状态联动。

你提出“订单服务作为中转站”的思路是合理的，尤其在当前项目有普通订单和拼团订单两种订单类型的情况下，订单服务确实最适合承担退款后续编排的决策中心。

我的建议是：

```text
退款服务负责退款申请单生命周期；
支付服务负责真正资金原路退款；
订单服务负责订单状态机推进，并根据订单类型决定通知库存和拼团；
库存服务、拼团服务不直接理解退款服务的业务细节。
```

当前退款服务主要需要重构的问题是：

```text
P0：退款申请、审批、退货发货、执行退款几个阶段需要重新定义清楚。
P0：订单服务需要新增退款拒绝状态，并补齐退款相关状态转移接口。
P0：executeRefund 不建议继续由退款服务同步 RPC 调用支付服务和订单服务，应改为事件/命令协作。
P1：用户退货发货需要新增 RPC 接口。
P1：application service 当前直接 DubboReference order/payment，不符合分层规范。
P1：退款状态常量当前散落字符串，应收敛到 Constants。
P2：退款成功后的库存/拼团联动应由订单服务统一中转。
```

---

## 一、你设想的退款业务流程是否合理

你设想的流程是：

```text
1. 用户收到货后，即订单 RECEIVED 后，申请退货退款。
2. 退款服务受理申请，生成退款单。
3. 订单状态转为 REFUND_APPLYING。
4. 管理员审批，同意或拒绝。
5. 同意后订单状态转为 REFUNDING。
6. 拒绝后订单状态转为退款拒绝状态。
7. 同意后用户手动发退货，在系统点击已发货。
8. 管理员收到退货后点击已收到退货。
9. 触发 executeRefund。
10. 资金退款、订单状态、库存、拼团后续联动。
```

这套流程整体合理，而且比现在代码里的“审批通过立即 executeRefund”更符合退货退款场景。

当前代码中 `approveRefund` 的实现是：

```text
approveRefund
-> refundDomainService.approve
-> executeRefund
```

也就是说管理员一同意，就马上执行资金退款。这个逻辑更像“仅退款”，不适合“退货退款”。

如果你的业务定位是“用户收到货后退货退款”，那应该改成：

```text
管理员同意退款申请
-> 退款单 APPROVED
-> 订单 REFUNDING
-> 等用户退货发货
-> 等管理员确认收到退货
-> 再执行资金退款
```

所以你审查里的这个判断是对的。

---

## 二、订单服务作为中转站是否合理

你问：

```text
为什么总让订单服务做中转站？
本质是订单服务才能得知订单类型，才能决定库存服务做什么行为，拼团服务做什么行为。
这个逻辑对吗？
```

我的判断：对，在当前项目里这是合理的。

原因有三个。

### 1. 订单服务拥有订单类型和订单状态

只有订单服务天然知道：

```text
这个订单是 NORMAL 还是 GROUP_BUY
订单当前是 RECEIVED / REFUND_APPLYING / REFUNDING / REFUNDED
是否属于拼团订单
是否已经成团
是否需要通知拼团服务
```

退款服务如果直接通知库存、拼团，就需要自己理解订单类型和拼团语义，会导致退款服务越做越重。

### 2. 退款服务不应该理解营销玩法

退款服务只应该理解：

```text
退款单申请
审批通过/拒绝
用户退货发货
管理员确认退货
退款执行结果
```

它不应该理解：

```text
拼团订单退款要通知 groupbuy.member.refund
普通订单不通知拼团
库存是返还、释放还是其他动作
```

这些都应该由订单服务根据订单上下文决策。

### 3. 订单服务是订单状态机主权方

退款流程最终一定要改变订单状态。

所以让订单服务先消费退款事件，再由订单服务决定是否通知库存/拼团，能保持状态机主权清晰。

推荐链路：

```text
refund 服务发布 RefundApprovedEvent / RefundRejectedEvent / RefundSucceededEvent
-> order 服务消费并推进订单状态
-> order 服务根据订单类型发送库存/拼团相关 Command/Event
```

所以你的“订单服务作为中转站”的逻辑是成立的。

---

## 三、退款服务当前代码的问题

### 1. approveRefund 不应该立即 executeRefund

当前：

```text
RefundApplicationService.approveRefund
-> refundDomainService.approve
-> executeRefund
```

问题：

```text
审批通过只是允许用户退货，不等于可以立即资金退款。
```

目标：

```text
approveRefund
-> 退款单 APPLIED -> APPROVED
-> 发布 RefundApprovedEvent
-> order 服务消费后订单 REFUND_APPLYING -> REFUNDING
-> 用户退货发货
-> 管理员确认收到退货
-> executeRefund
```

### 2. 缺少用户退货发货接口

你提出需要新增一个 RPC 接口，这是对的。

建议新增：

```text
shipRefundGoods(ShipRefundGoodsCommandDTO request)
```

语义：用户在退单审批通过后填写退货物流并点击“已发货”。

退款单状态建议：

```text
APPROVED -> RETURN_SHIPPED
```

字段建议补充：

```text
returnLogisticsCompany
returnLogisticsNo
returnShipTime
```

### 3. executeRefund 触发时机应该后移

`executeRefund` 应该由管理员“已收到退货”触发。

也就是说：

```text
管理员确认收到退货
-> refund RPC receiveRefundGoods 或 executeRefund
-> 退款单 RETURN_SHIPPED -> REFUNDING
-> 通知支付服务执行资金退款
```

命名上我建议拆成两个动作会更清楚：

```text
receiveRefundGoods：管理员确认收到退货
executeRefund：执行资金退款
```

但如果你想减少接口，可以让 `executeRefund` 表示“管理员确认收到退货并执行退款”。

### 4. application service 直接依赖 order/payment RPC

当前：

```text
@DubboReference IOrderService orderService
@DubboReference IPaymentService paymentService
```

这不符合你现在统一的分层风格。

更合理的是：

```text
refund-domain 定义 OrderProvider / PaymentProvider 或 PaymentRefundProvider 接口
refund-infrastructure 实现这些 ACL
refund-domain service 组织 repository 和 acl 调用
refund-application 负责事务入口、DTO 转换、发布 Event/Command
```

不过这里要注意：如果 executeRefund 改为 MQ 协作，那么退款服务不一定需要同步调用订单服务，甚至可以减少对 order RPC 的依赖。

### 5. 退款状态字符串应收敛

当前 `RefundOrder` 里直接写字符串：

```text
APPLIED
APPROVED
REJECTED
REFUNDING
SUCCESS
```

建议迁移到：

```text
refund-types/common/Constants.java
```

例如：

```text
RefundStatus.APPLIED
RefundStatus.APPROVED
RefundStatus.REJECTED
RefundStatus.RETURN_SHIPPED
RefundStatus.RETURN_RECEIVED
RefundStatus.REFUNDING
RefundStatus.SUCCESS
RefundStatus.FAILED
```

---

## 四、订单状态需要补什么

当前订单状态已有：

```text
REFUND_APPLYING
REFUNDING
REFUNDED
```

缺少你提到的“拒绝退单”状态。

建议新增：

```text
REFUND_REJECTED
```

状态语义：

```text
退款申请被管理员拒绝，订单从 REFUND_APPLYING 回到一个明确的拒绝态。
```

这里有一个业务选择：拒绝后订单是否回到 `RECEIVED`，还是保持 `REFUND_REJECTED`？

我建议新增 `REFUND_REJECTED`，而不是直接回到 `RECEIVED`。

原因：

```text
1. 用户能看到申请被拒绝的历史状态。
2. 后续是否允许再次申请退款可以根据 REFUND_REJECTED 决定。
3. 审批结果在订单状态上可见。
```

订单状态流转建议：

```text
RECEIVED -> REFUND_APPLYING
REFUND_APPLYING -> REFUNDING
REFUND_APPLYING -> REFUND_REJECTED
REFUNDING -> REFUNDED
```

如果允许拒绝后再次申请，可以设计为：

```text
REFUND_REJECTED -> REFUND_APPLYING
```

但这个不是本阶段必须。

---

## 五、executeRefund 应该 RPC 还是消息

你问 executeRefund 当前是 RPC，但是否可以做成消息，订单和支付服务并行处理。

我的看法是：**可以做成消息，而且更符合当前服务拆分。**

但要区分两个动作：

### 1. 管理员确认收到退货

这是退款服务的 RPC 能力。

```text
管理员点击已收到退货
-> refund RPC receiveRefundGoods / executeRefund
-> refund 服务将退款单改为 REFUNDING
```

### 2. 请求支付服务执行资金退款

这是退款服务对支付服务发出的动作指令。

按照 Event / Command 分野，它应该是 Command：

```text
RefundPaymentCommand
```

定义方：

```text
payment 服务
```

原因：

```text
支付服务是命令处理方，负责执行资金退款。
```

位置建议：

```text
payment-api/api.command/RefundPaymentCommand.java
```

发送方：

```text
refund 服务
```

消费方：

```text
payment 服务
```

这比退款服务同步 RPC 调用 `paymentService.refundPayment` 更适合异步解耦。

### 3. 支付服务退款成功后怎么办

支付服务完成资金退款后，应发布：

```text
PaymentRefundedEvent
```

定义方：

```text
payment 服务
```

消费者：

```text
refund 服务
order 服务
```

两种设计都可以：

#### 方案 A：refund 服务消费 PaymentRefundedEvent 后发布 RefundSucceededEvent

```text
payment 发布 PaymentRefundedEvent
-> refund 服务消费，退款单 REFUNDING -> SUCCESS
-> refund 服务发布 RefundSucceededEvent
-> order 服务消费，订单 REFUNDING -> REFUNDED，并通知库存/拼团
```

优点：

```text
退款单状态由退款服务自己收口
订单服务只关注退款服务最终结果
```

我更推荐这个。

#### 方案 B：order 服务直接消费 PaymentRefundedEvent

```text
payment 发布 PaymentRefundedEvent
-> order 服务消费，订单 REFUNDING -> REFUNDED
-> refund 服务也消费，退款单 SUCCESS
```

优点是链路短，缺点是订单服务直接关心支付退款完成，退款服务存在感变弱。

当前项目更建议方案 A。

---

## 六、推荐退款主链路

### 1. 用户申请退款

```text
用户提交退款申请
-> refund RPC applyForRefundOrder
-> refund 服务创建 RefundOrder，状态 APPLIED
-> refund 服务发布 RefundAppliedEvent
-> order 服务消费 RefundAppliedEvent
-> 订单 RECEIVED -> REFUND_APPLYING
```

`RefundAppliedEvent` 定义：

```text
refund-api/api.event/RefundAppliedEvent
```

原因：退款申请是 refund 服务受理并产生的事实。

### 2. 管理员拒绝退款

```text
管理员拒绝
-> refund RPC rejectRefund
-> refund 单 APPLIED -> REJECTED
-> refund 服务发布 RefundRejectedEvent
-> order 服务消费 RefundRejectedEvent
-> 订单 REFUND_APPLYING -> REFUND_REJECTED
```

### 3. 管理员同意退款

```text
管理员同意
-> refund RPC approveRefund
-> refund 单 APPLIED -> APPROVED
-> refund 服务发布 RefundApprovedEvent
-> order 服务消费 RefundApprovedEvent
-> 订单 REFUND_APPLYING -> REFUNDING
```

注意：此时还不执行资金退款，只是进入退货退款流程。

### 4. 用户退货发货

```text
用户填写退货物流并点击已发货
-> refund RPC shipRefundGoods
-> refund 单 APPROVED -> RETURN_SHIPPED
```

是否需要通知订单服务？

本阶段可以不通知。订单状态仍是 `REFUNDING` 即可。

### 5. 管理员确认收到退货并执行退款

```text
管理员确认收到退货
-> refund RPC executeRefund 或 receiveRefundGoods
-> refund 单 RETURN_SHIPPED -> REFUNDING
-> refund 服务发送 RefundPaymentCommand 给 payment 服务
```

### 6. 支付服务退款成功

```text
payment 服务消费 RefundPaymentCommand
-> 调支付宝退款
-> 发布 PaymentRefundedEvent
```

### 7. 退款服务收口退款单

```text
refund 服务消费 PaymentRefundedEvent
-> refund 单 REFUNDING -> SUCCESS
-> 发布 RefundSucceededEvent
```

### 8. 订单服务收口订单和后续联动

```text
order 服务消费 RefundSucceededEvent
-> 订单 REFUNDING -> REFUNDED
-> order 服务根据订单类型决定：
   - 通知库存服务返还/调整库存
   - 如果是拼团订单，通知拼团服务成员退款
   - 普通订单不通知拼团
```

这条链路和你“订单服务作为中转站”的想法一致。

---

## 七、退款服务应定义哪些消息契约

### 1. refund-api/api.event

退款服务作为事实发生方，建议定义：

```text
RefundAppliedEvent
RefundApprovedEvent
RefundRejectedEvent
RefundSucceededEvent
```

字段建议：

```text
eventId
refundId
refundNo
orderId
userId
occurredAt
```

`RefundRejectedEvent` 额外：

```text
rejectReason
```

`RefundSucceededEvent` 额外可选：

```text
paymentNo
```

### 2. refund-api/api.command

当前不一定需要。

退款服务本阶段主要对外提供 RPC 能力，暂时没有其他服务异步命令退款服务的强需求。

如果后续订单服务要异步要求退款服务创建退款单，才需要定义：

```text
CreateRefundCommand
```

但当前用户申请退款是 RPC，所以不需要。

---

## 八、支付服务应补充的消息契约

这部分虽然不属于退款服务本身，但退款链路需要支付服务配合。

### 1. payment-api/api.command

建议新增：

```text
RefundPaymentCommand
```

定义方：payment 服务。

原因：支付服务负责处理资金退款动作。

字段建议：

```text
commandId
refundNo
orderId
refundReason
requestedAt
```

可选：

```text
amount
paymentNo
```

### 2. payment-api/api.event

建议新增：

```text
PaymentRefundedEvent
```

定义方：payment 服务。

字段建议：

```text
eventId
refundNo
orderId
paymentNo
occurredAt
```

可选：

```text
amount
channelOrderNo
```

---

## 九、订单服务应补充的能力

订单服务需要配合新增：

```text
REFUND_REJECTED 状态
```

以及状态推进方法：

```text
markRefundApplying(orderId)
markRefunding(orderId)
markRefundRejected(orderId)
markRefunded(orderId)
```

其中当前已有部分方法，但要检查状态前置条件。

建议前置状态：

```text
RECEIVED -> REFUND_APPLYING
REFUND_APPLYING -> REFUNDING
REFUND_APPLYING -> REFUND_REJECTED
REFUNDING -> REFUNDED
```

订单服务消费者：

```text
RefundAppliedConsumer       消费 RefundAppliedEvent
RefundApprovedConsumer      消费 RefundApprovedEvent
RefundRejectedConsumer      消费 RefundRejectedEvent
RefundSucceededConsumer     消费 RefundSucceededEvent
```

其中 `RefundSucceededConsumer` 除了改订单状态，还负责根据订单类型继续通知：

```text
库存服务
拼团服务
```

---

## 十、退款状态建议

退款单状态建议：

```text
APPLIED          已申请，待审批
APPROVED         审批通过，等待用户退货
REJECTED         审批拒绝
RETURN_SHIPPED   用户已退货发货
REFUNDING        退款处理中
SUCCESS          退款成功
FAILED           退款失败
```

状态流转：

```text
APPLIED -> APPROVED -> RETURN_SHIPPED -> REFUNDING -> SUCCESS
APPLIED -> REJECTED
REFUNDING -> FAILED
FAILED -> REFUNDING  可选，用于重试
```

当前代码里的：

```text
APPROVED -> REFUNDING -> SUCCESS
```

需要插入：

```text
RETURN_SHIPPED
```

否则无法表达“用户已退货，等待管理员收货”。

---

## 十一、是否需要 executeRefund RPC

可以保留，但语义要改。

当前：

```text
executeRefund = 退款服务同步调用支付服务退款
```

建议：

```text
executeRefund = 管理员确认收到退货，并触发资金退款命令
```

也就是说：

```text
executeRefund RPC
-> refund 单 RETURN_SHIPPED -> REFUNDING
-> 发送 RefundPaymentCommand
-> 返回
```

真正资金退款结果由支付服务异步通过 `PaymentRefundedEvent` 返回。

如果想让名字更准确，也可以改为：

```text
receiveRefundGoods
```

然后内部触发退款命令。

但为了减少接口改动，保留 `executeRefund` 也可以。

---

## 十二、分层职责建议

### 当前问题

`RefundApplicationService` 当前直接：

```text
@DubboReference IOrderService
@DubboReference IPaymentService
```

并在 application service 中编排：

```text
查询订单
调用支付退款
退款单成功
```

这和你现在统一的项目风格不一致。

### 建议目标

`refund-domain` 定义：

```text
RefundOrderRepository
OrderProvider
PaymentProvider 或 PaymentRefundProvider
```

`refund-infrastructure` 实现：

```text
OrderProviderImpl
PaymentProviderImpl
RocketMqIntegrationEventPublisher
```

`refund-application`：

```text
1. 接收 RPC DTO。
2. 开事务。
3. 调 RefundDomainService。
4. 发布 RefundAppliedEvent / RefundApprovedEvent / RefundRejectedEvent / RefundSucceededEvent。
5. 发送 payment-api/api.command.RefundPaymentCommand。
6. 不直接 DubboReference order/payment。
```

不过如果 `RefundPaymentCommand` 改为 MQ 后，application service 可以不再同步依赖 `IPaymentService`。

---

## 十三、推荐落地顺序

### 第一阶段：明确退款状态机

```text
1. refund-types 增加 RefundStatus 常量。
2. RefundOrder 增加 RETURN_SHIPPED、FAILED 等状态。
3. approve 不再自动 executeRefund。
4. 新增 shipRefundGoods 行为。
5. executeRefund 改为 RETURN_SHIPPED -> REFUNDING。
```

### 第二阶段：退款服务 RPC 能力

```text
1. 保留 applyForRefundOrder。
2. 保留 approveRefund。
3. 保留 rejectRefund。
4. 新增 shipRefundGoods。
5. 保留 executeRefund，但调整语义为管理员确认收到退货并触发退款。
6. 保留 queryRefund。
```

### 第三阶段：退款服务 Event

```text
1. refund-api/api.event/RefundAppliedEvent。
2. refund-api/api.event/RefundApprovedEvent。
3. refund-api/api.event/RefundRejectedEvent。
4. refund-api/api.event/RefundSucceededEvent。
5. application 在对应状态真实变更后发布事件。
```

### 第四阶段：支付服务配合

```text
1. payment-api/api.command/RefundPaymentCommand。
2. payment-trigger/mq/RefundPaymentConsumer。
3. payment 服务消费命令后调用支付宝退款。
4. payment-api/api.event/PaymentRefundedEvent。
5. payment 服务退款成功后发布 PaymentRefundedEvent。
```

### 第五阶段：退款服务消费支付退款成功

```text
1. refund-trigger/mq/PaymentRefundedConsumer。
2. 消费 PaymentRefundedEvent。
3. 退款单 REFUNDING -> SUCCESS。
4. 发布 RefundSucceededEvent。
```

### 第六阶段：订单服务中转

```text
1. OrderStatus 新增 REFUND_REJECTED。
2. 订单服务消费 RefundAppliedEvent：RECEIVED -> REFUND_APPLYING。
3. 订单服务消费 RefundApprovedEvent：REFUND_APPLYING -> REFUNDING。
4. 订单服务消费 RefundRejectedEvent：REFUND_APPLYING -> REFUND_REJECTED。
5. 订单服务消费 RefundSucceededEvent：REFUNDING -> REFUNDED。
6. RefundSucceeded 后，订单服务根据订单类型通知库存/拼团。
```

---

## 十四、最终建议

你的退款流程理解是合理的。尤其是这两个判断：

```text
1. 审批通过不等于立刻退款，用户还需要退货发货，管理员还需要确认收到退货。
2. 订单服务作为退款完成后的中转站是合理的，因为订单服务拥有订单类型和订单状态，能决定是否通知库存和拼团。
```

我建议最终主链路整理为：

```text
用户申请退款
-> refund 创建退款单 APPLIED
-> 发布 RefundAppliedEvent
-> order RECEIVED -> REFUND_APPLYING

管理员同意
-> refund APPLIED -> APPROVED
-> 发布 RefundApprovedEvent
-> order REFUND_APPLYING -> REFUNDING

用户退货发货
-> refund APPROVED -> RETURN_SHIPPED

管理员确认收到退货并执行退款
-> refund RETURN_SHIPPED -> REFUNDING
-> 发送 RefundPaymentCommand 给 payment

payment 退款成功
-> 发布 PaymentRefundedEvent
-> refund REFUNDING -> SUCCESS
-> refund 发布 RefundSucceededEvent
-> order REFUNDING -> REFUNDED
-> order 根据订单类型通知库存和拼团
```

退款服务本身不用做重，只要把退款单状态机和消息边界理顺即可。真正复杂的库存、拼团差异判断，继续放在订单服务中转，这是符合当前项目结构的。
