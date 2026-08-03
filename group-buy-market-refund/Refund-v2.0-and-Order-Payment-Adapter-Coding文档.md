# Refund v2.0 + Order / Payment 小适配 Coding 文档

## 一、改造背景

退款服务当前已经有基础 RPC 能力：

```text
applyForRefundOrder
approveRefund
rejectRefund
executeRefund
queryRefund
```

但当前实现更像“审批通过后立即退款”的简化流程，不符合本项目现在确认的“用户收到货后退货退款”业务预期。

当前主要问题：

1. `approveRefund` 审批通过后直接调用 `executeRefund`，不符合退货退款流程。
2. 缺少“用户退货发货”能力。
3. `executeRefund` 当前同步调用支付服务 RPC 并直接将退款单置为成功，缺少异步退款结果确认。
4. `RefundApplicationService` 直接 `DubboReference` 订单服务和支付服务，不符合当前统一的分层风格。
5. 退款状态直接写字符串，未收敛到 constants。
6. 订单服务缺少 `REFUND_REJECTED` 状态。
7. 退款成功后的库存、拼团联动应该由订单服务统一中转，而不是退款服务直接理解订单类型。
8. 支付服务需要补充异步退款命令和退款成功事件。

本次 coding 文档目标：

```text
1. 完成 refund 服务 v2.0 退货退款主链路。
2. 对 order 服务做小适配：新增退款拒绝状态、消费退款事件、退款成功后中转库存/拼团。
3. 对 payment 服务做小适配：消费退款支付命令，发布支付退款成功事件。
4. 严格采用 Event / Command 消息契约分野。
```

---

## 二、业务流程目标

### 1. 主链路

目标退款主链路：

```text
用户申请退款
-> refund 服务创建退款单 APPLIED
-> refund 发布 RefundAppliedEvent
-> order 消费，订单 RECEIVED -> REFUND_APPLYING

管理员同意退款
-> refund 单 APPLIED -> APPROVED
-> refund 发布 RefundApprovedEvent
-> order 消费，订单 REFUND_APPLYING -> REFUNDING

用户退货发货
-> refund 单 APPROVED -> RETURN_SHIPPED

管理员确认收到退货并执行退款
-> refund 单 RETURN_SHIPPED -> REFUNDING
-> refund 发送 RefundPaymentCommand 给 payment

payment 执行资金退款成功
-> payment 发布 PaymentRefundedEvent
-> refund 消费，退款单 REFUNDING -> SUCCESS
-> refund 发布 RefundSucceededEvent
-> order 消费，订单 REFUNDING -> REFUNDED
-> order 根据订单类型通知库存/拼团
```

### 2. 拒绝链路

```text
用户申请退款
-> refund 单 APPLIED
-> refund 发布 RefundAppliedEvent
-> order RECEIVED -> REFUND_APPLYING

管理员拒绝退款
-> refund 单 APPLIED -> REJECTED
-> refund 发布 RefundRejectedEvent
-> order REFUND_APPLYING -> REFUND_REJECTED
```

### 3. 服务职责

```text
refund 服务：退款单状态机主权方，只维护退款单生命周期。
payment 服务：资金退款执行方，负责调用支付宝退款。
order 服务：订单状态机主权方，负责根据订单类型中转库存/拼团。
inventory 服务：只响应订单服务发出的库存退款/返还相关消息。
groupbuy 服务：只响应订单服务发出的拼团成员退款相关消息。
```

---

## 三、Event / Command 契约规则

本次改造采用以下规则：

```text
Event：表示已经发生的业务事实，由事实发生方定义。
Command：表示要求目标服务执行动作，由命令处理方 / 能力提供方定义。
DTO：只用于 RPC / HTTP / 查询入参出参，不作为 MQ 消息默认命名。
```

套用到退款链路：

```text
RefundAppliedEvent      Event，refund 服务定义，表示退款申请已创建。
RefundApprovedEvent     Event，refund 服务定义，表示退款申请已审批通过。
RefundRejectedEvent     Event，refund 服务定义，表示退款申请已被拒绝。
RefundSucceededEvent    Event，refund 服务定义，表示退款单已成功完成。

RefundPaymentCommand    Command，payment 服务定义，表示要求支付服务执行资金退款。
PaymentRefundedEvent    Event，payment 服务定义，表示支付服务已完成资金退款。
```

---

## 四、refund 服务 v2.0 改造

### 1. refund-api 新增 event 包

目标路径：

```text
group-buy-market-refund-api
└── src/main/java/com/github/chenzm77/refund/api/event
    ├── RefundAppliedEvent.java
    ├── RefundApprovedEvent.java
    ├── RefundRejectedEvent.java
    └── RefundSucceededEvent.java
```

#### RefundAppliedEvent 字段建议

```text
eventId
refundId
refundNo
orderId
userId
occurredAt
```

#### RefundApprovedEvent 字段建议

```text
eventId
refundId
refundNo
orderId
userId
approveUserId
occurredAt
```

#### RefundRejectedEvent 字段建议

```text
eventId
refundId
refundNo
orderId
userId
rejectReason
occurredAt
```

#### RefundSucceededEvent 字段建议

```text
eventId
refundId
refundNo
orderId
userId
occurredAt
```

可选字段：

```text
paymentNo
amount
```

如果 refund 服务当前无法直接获得 paymentNo / amount，可先不放。

### 2. refund-api 新增 DTO

新增用户退货发货 RPC 入参：

```text
group-buy-market-refund-api/src/main/java/com/github/chenzm77/refund/api/dto/ShipRefundGoodsCommandDTO.java
```

字段建议：

```text
refundId
refundNo
returnLogisticsCompany
returnLogisticsNo
```

说明：

- `refundId` 和 `refundNo` 至少传一个。
- `returnLogisticsCompany` / `returnLogisticsNo` 记录用户退货物流信息。

### 3. IRefundService 调整

当前：

```text
ApplyRefundResponseDTO applyForRefundOrder(ApplyRefundCommandDTO request);
void approveRefund(ApproveRefundCommandDTO request);
void rejectRefund(RejectRefundCommandDTO request);
void executeRefund(ExecuteRefundCommandDTO request);
RefundDTO queryRefund(QueryRefundRequestDTO request);
```

目标：

```text
ApplyRefundResponseDTO applyForRefundOrder(ApplyRefundCommandDTO request);
void approveRefund(ApproveRefundCommandDTO request);
void rejectRefund(RejectRefundCommandDTO request);
void shipRefundGoods(ShipRefundGoodsCommandDTO request);
void executeRefund(ExecuteRefundCommandDTO request);
RefundDTO queryRefund(QueryRefundRequestDTO request);
```

语义：

```text
applyForRefundOrder：用户申请退货退款。
approveRefund：管理员同意退款申请，但不执行资金退款。
rejectRefund：管理员拒绝退款申请。
shipRefundGoods：用户退货发货。
executeRefund：管理员确认收到退货，并触发支付服务执行资金退款。
```

### 4. RefundStatus 常量

新增或完善：

```text
group-buy-market-refund-types/src/main/java/com/github/chenzm77/refund/types/common/Constants.java
```

建议：

```text
public class Constants {
    public static class RefundStatus {
        public static final String APPLIED = "APPLIED";
        public static final String APPROVED = "APPROVED";
        public static final String REJECTED = "REJECTED";
        public static final String RETURN_SHIPPED = "RETURN_SHIPPED";
        public static final String REFUNDING = "REFUNDING";
        public static final String SUCCESS = "SUCCESS";
        public static final String FAILED = "FAILED";
    }
}
```

`RefundOrder` 中禁止继续直接使用裸字符串。

### 5. RefundOrder 聚合状态机

目标状态流转：

```text
APPLIED -> APPROVED -> RETURN_SHIPPED -> REFUNDING -> SUCCESS
APPLIED -> REJECTED
REFUNDING -> FAILED
FAILED -> REFUNDING，可选，用于重试
```

需要的方法：

```text
apply(refundNo, orderId, userId, reason)
approve(approveUserId)
reject(rejectReason)
shipGoods(returnLogisticsCompany, returnLogisticsNo)
refunding()
success()
fail(failReason)
```

其中：

```text
approve：APPLIED -> APPROVED
reject：APPLIED -> REJECTED
shipGoods：APPROVED -> RETURN_SHIPPED
refunding：RETURN_SHIPPED -> REFUNDING
success：REFUNDING -> SUCCESS
fail：REFUNDING -> FAILED
```

### 6. RefundOrder 字段补充

当前字段：

```text
id
refundNo
orderId
userId
reason
status
approveUserId
approveTime
rejectReason
failReason
createTime
updateTime
```

建议补充：

```text
returnLogisticsCompany
returnLogisticsNo
returnShipTime
refundTime
```

如果数据库表暂时不改，也至少要在 coding 文档中标明需要同步修改 PO / Mapper / SQL。

同步修改：

```text
RefundOrderPO
RefundOrderMapper
RefundOrderRepositoryImpl
数据库表字段
DTO 转换
```

### 7. RefundDomainService 调整

目标接口：

```text
RefundOrder apply(Long orderId, Long userId, String reason);
RefundOrder approve(Long refundId, Long approveUserId);
RefundOrder reject(Long refundId, String rejectReason);
RefundOrder shipGoods(Long refundId, String refundNo, String logisticsCompany, String logisticsNo);
RefundOrder execute(Long refundId, String refundNo);
RefundOrder successByRefundNo(String refundNo);
RefundOrder failByRefundNo(String refundNo, String failReason);
RefundOrder get(Long refundId, String refundNo);
```

说明：

- `approve` 不再调用 `execute`。
- `execute` 只负责退款单 `RETURN_SHIPPED -> REFUNDING`。
- `successByRefundNo` 由消费 `PaymentRefundedEvent` 时调用。

### 8. RefundApplicationService 调整

当前需要删除：

```text
@DubboReference IOrderService orderService
@DubboReference IPaymentService paymentService
```

目标职责：

```text
1. 接收 RPC DTO。
2. 调 RefundDomainService。
3. 发布 refund-api/api.event 事件。
4. 在 executeRefund 时发送 payment-api/api.command.RefundPaymentCommand。
5. 消费 PaymentRefundedEvent 后，调用 domain success，再发布 RefundSucceededEvent。
```

具体行为：

```text
applyForRefundOrder
-> domain.apply
-> publish RefundAppliedEvent
-> return ApplyRefundResponseDTO

approveRefund
-> domain.approve
-> publish RefundApprovedEvent

rejectRefund
-> domain.reject
-> publish RefundRejectedEvent

shipRefundGoods
-> domain.shipGoods

executeRefund
-> domain.execute
-> send RefundPaymentCommand

handlePaymentRefunded
-> domain.successByRefundNo
-> publish RefundSucceededEvent
```

### 9. refund-trigger 新增 MQ Consumer

新增：

```text
group-buy-market-refund-trigger/src/main/java/com/github/chenzm77/refund/trigger/mq/PaymentRefundedConsumer.java
```

消费：

```text
payment-api/api.event.PaymentRefundedEvent
```

逻辑：

```text
1. 接收 PaymentRefundedEvent。
2. 调 RefundApplicationService.handlePaymentRefunded(event)。
3. 退款单 REFUNDING -> SUCCESS。
4. 发布 RefundSucceededEvent。
```

### 10. refund-infrastructure 新增消息发布实现

如果当前 refund 服务没有 MQ publisher，需要新增。

建议：

```text
refund-domain 或 refund-app 定义 IntegrationEventPublisher / CommandPublisher 接口。
refund-infrastructure 实现 RocketMqIntegrationEventPublisher。
```

至少需要支持发送：

```text
RefundAppliedEvent
RefundApprovedEvent
RefundRejectedEvent
RefundSucceededEvent
RefundPaymentCommand
```

其中 `RefundPaymentCommand` 类型来自 `payment-api/api.command`。

---

## 五、payment 服务小适配

### 1. payment-api 新增 command

新增：

```text
group-buy-market-payment-api
└── src/main/java/com/github/chenzm77/payment/api/command
    └── RefundPaymentCommand.java
```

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

说明：

- `RefundPaymentCommand` 是 MQ Command。
- 定义方是 payment 服务，因为支付服务是资金退款命令处理方。
- 不要复用 `payment-api/dto/RefundPaymentCommandDTO` 作为 MQ 消息。

### 2. payment-api 新增 event

新增：

```text
group-buy-market-payment-api
└── src/main/java/com/github/chenzm77/payment/api/event
    └── PaymentRefundedEvent.java
```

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

说明：

- `PaymentRefundedEvent` 表示支付服务已经完成资金退款。
- 事实发生方是 payment 服务，所以定义在 `payment-api/api.event`。

### 3. payment-trigger 新增 RefundPaymentConsumer

新增：

```text
group-buy-market-payment-trigger/src/main/java/com/github/chenzm77/payment/trigger/mq/RefundPaymentConsumer.java
```

消费：

```text
payment-api/api.command.RefundPaymentCommand
```

逻辑：

```text
1. 接收 RefundPaymentCommand。
2. 调 PaymentApplicationService.refundPayment(command)。
3. 支付服务调用支付宝退款。
4. 退款成功后发布 PaymentRefundedEvent。
```

### 4. PaymentApplicationService 适配

当前支付服务已有 RPC：

```text
refundPayment(RefundPaymentCommandDTO request)
```

本次小适配建议：

```text
1. 保留 RPC refundPayment，避免破坏已有接口。
2. 新增重载或新方法处理 MQ RefundPaymentCommand。
3. MQ Command 内部可以转换为 RefundPaymentCommandDTO 或内部参数对象。
4. 支付成功退款后发布 PaymentRefundedEvent。
```

注意：

- 支付服务退款命令要幂等。
- 以 `refundNo` 作为幂等关键字段。
- 重复收到同一 `RefundPaymentCommand` 时，如果支付单已退款，应直接发布或忽略重复事件，具体按现有支付状态判断。

---

## 六、order 服务小适配

### 1. OrderStatus 新增 REFUND_REJECTED

位置：

```text
group-buy-market-order-types/src/main/java/com/github/chenzm77/order/types/common/Constants.java
```

新增：

```text
public static final String REFUND_REJECTED = "REFUND_REJECTED";
```

订单退款状态流转：

```text
RECEIVED -> REFUND_APPLYING
REFUND_APPLYING -> REFUNDING
REFUND_APPLYING -> REFUND_REJECTED
REFUNDING -> REFUNDED
```

### 2. Order 聚合调整

位置：

```text
group-buy-market-order-domain/src/main/java/com/github/chenzm77/order/domain/order/model/aggregate/Order.java
```

建议方法：

```text
markRefundApplying()
  前置状态：RECEIVED
  后置状态：REFUND_APPLYING

markRefunding()
  前置状态：REFUND_APPLYING
  后置状态：REFUNDING

markRefundRejected()
  前置状态：REFUND_APPLYING
  后置状态：REFUND_REJECTED

markRefunded()
  前置状态：REFUNDING
  后置状态：REFUNDED
```

当前 `markRefundApplying`、`markRefunding`、`markRefunded` 如果没有前置状态校验，需要补上。

### 3. OrderDomainService 调整

新增：

```text
void markRefundRejected(Long orderId);
```

检查并调整：

```text
markRefundApplying(Long orderId)
markRefunding(Long orderId)
markRefunded(Long orderId)
```

确保 CAS 前置状态：

```text
RECEIVED -> REFUND_APPLYING
REFUND_APPLYING -> REFUNDING
REFUND_APPLYING -> REFUND_REJECTED
REFUNDING -> REFUNDED
```

### 4. order-trigger 新增 refund event consumers

订单服务需要消费 refund 服务发布的事件。

新增：

```text
RefundAppliedConsumer
RefundApprovedConsumer
RefundRejectedConsumer
RefundSucceededConsumer
```

消费类型：

```text
refund-api/api.event.RefundAppliedEvent
refund-api/api.event.RefundApprovedEvent
refund-api/api.event.RefundRejectedEvent
refund-api/api.event.RefundSucceededEvent
```

处理逻辑：

```text
RefundAppliedEvent：order RECEIVED -> REFUND_APPLYING
RefundApprovedEvent：order REFUND_APPLYING -> REFUNDING
RefundRejectedEvent：order REFUND_APPLYING -> REFUND_REJECTED
RefundSucceededEvent：order REFUNDING -> REFUNDED
```

### 5. RefundSucceeded 后的中转逻辑

`RefundSucceededConsumer` 在订单状态成功变为 `REFUNDED` 后，需要根据订单类型决定后续动作。

当前原则：

```text
库存和拼团不直接消费退款服务事件。
订单服务消费 RefundSucceededEvent 后统一中转。
```

普通订单：

```text
通知库存服务做退款库存处理。
不通知拼团服务。
```

拼团订单：

```text
通知库存服务做退款库存处理。
通知拼团服务做成员退款处理。
```

具体消息沿用订单服务当前已有库存/拼团退款 topic 或后续统一为 Command。

如果当前已有：

```text
INVENTORY_REFUND
groupbuy.member.refund
```

可先复用旧 topic，后续再统一消息契约。

---

## 七、数据库与 Mapper 修改

退款服务需要同步修改：

```text
refund_order 表
RefundOrderPO
RefundOrderMapper
RefundOrderRepositoryImpl
RefundOrder
RefundDTO
```

建议新增字段：

```text
return_logistics_company
return_logistics_no
return_ship_time
refund_time
```

对应 Java 字段：

```text
returnLogisticsCompany
returnLogisticsNo
returnShipTime
refundTime
```

如果当前暂不维护 SQL 脚本，也要确保 PO / Mapper 字段映射完整。

---

## 八、Topic / Tag 建议

如果项目当前已有 topic 常量，可先沿用，但建议最终语义如下。

### refund event topic

```text
Topic: refund.event.topic
Tag: RefundApplied
Message: RefundAppliedEvent

Topic: refund.event.topic
Tag: RefundApproved
Message: RefundApprovedEvent

Topic: refund.event.topic
Tag: RefundRejected
Message: RefundRejectedEvent

Topic: refund.event.topic
Tag: RefundSucceeded
Message: RefundSucceededEvent
```

### payment command topic

```text
Topic: payment.command.topic
Tag: RefundPayment
Message: RefundPaymentCommand
```

### payment event topic

```text
Topic: payment.event.topic
Tag: PaymentRefunded
Message: PaymentRefundedEvent
```

---

## 九、幂等要求

### 1. applyForRefundOrder 幂等

```text
以 orderId 查询退款单。
如果已存在，直接返回已有退款单。
如果不存在，再创建。
```

### 2. refund event 消费幂等

订单服务消费退款事件时：

```text
如果目标状态已经达到，可视为成功。
如果前置状态不满足，记录日志或抛业务异常。
```

### 3. executeRefund 幂等

```text
如果退款单已是 REFUNDING / SUCCESS，重复 executeRefund 不应重复发送 RefundPaymentCommand。
建议以状态真实变更结果控制是否发送命令。
```

### 4. RefundPaymentCommand 幂等

支付服务消费退款命令时：

```text
以 refundNo 做幂等。
已执行成功则不重复调用支付宝退款。
```

### 5. PaymentRefundedEvent 幂等

退款服务消费支付退款成功事件时：

```text
如果退款单已是 SUCCESS，直接返回。
如果退款单是 REFUNDING，则改为 SUCCESS 并发布 RefundSucceededEvent。
```

---

## 十、推荐实施顺序

### 阶段一：refund 服务状态机和 RPC

```text
1. 新增 RefundStatus 常量。
2. RefundOrder 增加 RETURN_SHIPPED、FAILED 状态逻辑。
3. RefundOrder 增加退货物流字段。
4. IRefundService 新增 shipRefundGoods。
5. RefundServiceRpc 实现 shipRefundGoods。
6. approveRefund 不再调用 executeRefund。
7. executeRefund 语义改为管理员确认收到退货并触发支付退款命令。
```

### 阶段二：refund 服务事件契约和发布

```text
1. refund-api/api.event 新增 RefundAppliedEvent。
2. refund-api/api.event 新增 RefundApprovedEvent。
3. refund-api/api.event 新增 RefundRejectedEvent。
4. refund-api/api.event 新增 RefundSucceededEvent。
5. RefundApplicationService 在 apply / approve / reject / paymentRefunded 后发布对应事件。
```

### 阶段三：payment 服务小适配

```text
1. payment-api/api.command 新增 RefundPaymentCommand。
2. payment-api/api.event 新增 PaymentRefundedEvent。
3. payment-trigger 新增 RefundPaymentConsumer。
4. payment app 支持处理 RefundPaymentCommand。
5. 支付退款成功后发布 PaymentRefundedEvent。
```

### 阶段四：refund 消费 payment 退款成功

```text
1. refund-trigger 新增 PaymentRefundedConsumer。
2. refund 服务消费 PaymentRefundedEvent。
3. refund 单 REFUNDING -> SUCCESS。
4. refund 发布 RefundSucceededEvent。
```

### 阶段五：order 服务小适配

```text
1. OrderStatus 新增 REFUND_REJECTED。
2. Order 聚合补充退款状态前置校验。
3. OrderDomainService 新增 markRefundRejected。
4. order-trigger 新增 RefundAppliedConsumer。
5. order-trigger 新增 RefundApprovedConsumer。
6. order-trigger 新增 RefundRejectedConsumer。
7. order-trigger 新增 RefundSucceededConsumer。
8. RefundSucceeded 后由 order 服务中转库存/拼团。
```

---

## 十一、不在本次处理的事项

本次不要扩大范围到：

```text
1. 不重构整个订单服务。
2. 不重构整个支付服务。
3. 不设计仅退款流程。
4. 不设计退货物流轨迹。
5. 不设计退款失败后的完整人工重试后台。
6. 不全量统一库存/拼团消息契约，只在订单中转时尽量复用现有消息。
7. 不引入 outbox，消息一致性先靠幂等和状态机控制。
```

---

## 十二、最终验收标准

```text
[ ] refund-api 存在 RefundAppliedEvent。
[ ] refund-api 存在 RefundApprovedEvent。
[ ] refund-api 存在 RefundRejectedEvent。
[ ] refund-api 存在 RefundSucceededEvent。
[ ] refund-api 存在 ShipRefundGoodsCommandDTO。
[ ] IRefundService 存在 shipRefundGoods。
[ ] approveRefund 不再直接 executeRefund。
[ ] RefundOrder 支持 APPLIED -> APPROVED -> RETURN_SHIPPED -> REFUNDING -> SUCCESS。
[ ] RefundOrder 支持 APPLIED -> REJECTED。
[ ] RefundApplicationService 不再直接 DubboReference IOrderService。
[ ] RefundApplicationService 不再同步调用 IPaymentService.refundPayment。
[ ] executeRefund 发送 payment-api/api.command.RefundPaymentCommand。
[ ] payment-api 存在 RefundPaymentCommand。
[ ] payment-api 存在 PaymentRefundedEvent。
[ ] payment 服务可以消费 RefundPaymentCommand。
[ ] payment 服务退款成功后发布 PaymentRefundedEvent。
[ ] refund 服务可以消费 PaymentRefundedEvent。
[ ] refund 服务消费 PaymentRefundedEvent 后发布 RefundSucceededEvent。
[ ] order 服务新增 REFUND_REJECTED。
[ ] order 服务消费 RefundAppliedEvent。
[ ] order 服务消费 RefundApprovedEvent。
[ ] order 服务消费 RefundRejectedEvent。
[ ] order 服务消费 RefundSucceededEvent。
[ ] RefundSucceeded 后订单服务负责中转库存/拼团。
[ ] refund、order、payment 三个服务相关模块编译通过。
```

---

## 十三、给 AI 的执行提示词

可以直接将以下提示词喂给 AI 执行本次三服务小改造：

```text
请根据《Refund v2.0 + Order / Payment 小适配 Coding 文档》改造 group-buy-market-refund，并对 group-buy-market-order、group-buy-market-payment 做必要小适配。

业务规则：
1. 退款服务负责退款单生命周期。
2. 支付服务负责真正资金退款。
3. 订单服务负责订单状态机，并根据订单类型中转库存和拼团。
4. 用户收到货后才能申请退货退款。
5. 管理员审批通过后不立即退款，用户需要先退货发货。
6. 管理员确认收到退货后才触发资金退款。

消息契约规则：
1. Event 表示已经发生的业务事实，由事实发生方定义。
2. Command 表示要求目标服务执行动作，由命令处理方定义。
3. DTO 只用于 RPC/查询入参出参。

refund 服务改造：
1. 新增 refund-api/api.event.RefundAppliedEvent。
2. 新增 refund-api/api.event.RefundApprovedEvent。
3. 新增 refund-api/api.event.RefundRejectedEvent。
4. 新增 refund-api/api.event.RefundSucceededEvent。
5. 新增 ShipRefundGoodsCommandDTO 和 IRefundService.shipRefundGoods。
6. RefundOrder 增加 RETURN_SHIPPED、FAILED 等状态，并补充退货物流字段。
7. approveRefund 不得再调用 executeRefund。
8. shipRefundGoods 将退款单 APPROVED -> RETURN_SHIPPED。
9. executeRefund 将退款单 RETURN_SHIPPED -> REFUNDING，并发送 payment-api/api.command.RefundPaymentCommand。
10. refund 服务消费 payment-api/api.event.PaymentRefundedEvent 后，将退款单 REFUNDING -> SUCCESS，并发布 RefundSucceededEvent。
11. RefundApplicationService 不要直接 DubboReference IOrderService / IPaymentService。

payment 服务小适配：
1. payment-api/api.command 新增 RefundPaymentCommand。
2. payment-api/api.event 新增 PaymentRefundedEvent。
3. payment-trigger 新增 RefundPaymentConsumer。
4. payment 服务消费 RefundPaymentCommand 后执行支付宝退款。
5. 支付退款成功后发布 PaymentRefundedEvent。

order 服务小适配：
1. OrderStatus 新增 REFUND_REJECTED。
2. Order 聚合补充退款状态前置校验。
3. OrderDomainService 新增 markRefundRejected。
4. order-trigger 新增消费者消费 RefundAppliedEvent、RefundApprovedEvent、RefundRejectedEvent、RefundSucceededEvent。
5. RefundAppliedEvent：订单 RECEIVED -> REFUND_APPLYING。
6. RefundApprovedEvent：订单 REFUND_APPLYING -> REFUNDING。
7. RefundRejectedEvent：订单 REFUND_APPLYING -> REFUND_REJECTED。
8. RefundSucceededEvent：订单 REFUNDING -> REFUNDED，并由订单服务根据订单类型通知库存和拼团。

范围限制：
1. 不重构整个订单服务。
2. 不重构整个支付服务。
3. 不设计仅退款流程。
4. 不设计退货物流轨迹。
5. 不全量统一库存/拼团消息契约。
6. 每完成一组修改后检查 import、Maven 依赖和编译错误。
```
