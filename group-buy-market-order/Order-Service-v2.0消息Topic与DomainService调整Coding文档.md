# Order Service v2.0 消息 Topic 与 DomainService 调整 Coding 文档

## 1. 改造目标

本次订单服务 v2.0 不大改其他服务代码，主要在 order-service 内部做两类收口：

```text
1. 将 OrderApplicationService 中发送给其他服务的 MQ topic 改成和消费者实际监听的行为 topic 对齐。
2. 对 OrderDomainService 中部分订单状态流转写法做轻量调整，让 Order 聚合根承担更多状态规则。
```

本次不做：

```text
1. 不统一全局 command topic + tag。
2. 不大改库存、拼团、支付、履约、退款服务消费者。
3. 不重做订单模型。
4. 不引入购物车、多 SKU 订单等玩法。
```

---

## 2. 当前判断

当前 order-service 的核心链路没有硬伤。

```text
创建订单
取消订单
支付成功
拼团成团
超时取消
发货
收货
退款状态流转
```

都可以继续保留。

本次只处理：

```text
订单服务发 MQ topic 和下游消费者 topic 不一致的问题。
```

以及：

```text
OrderDomainService 中一些状态流转可以更好地调用 Order 聚合根方法。
```

---

## 3. MQ Topic 策略

v2.0 采用：

```text
一个行为一个 topic
```

不采用：

```text
统一 command topic + tag
```

原因：

```text
1. 当前库存、拼团等消费者大多已经按行为 topic 设计。
2. 行为 topic 更直观，方便联调和排错。
3. v2.0 目标是架构自洽，不是做 MQ 治理平台化。
4. tag 方案可以留到后续通信契约统一迭代。
```

---

## 4. order-service Constants 调整

当前 order-service 中：

```java
public static class MqTopic {
    public static final String ORDER_DELAY_CANCEL = "order.delay.cancel";
    public static final String INVENTORY_COMMAND = "inventory.command.topic";
    public static final String GROUPBUY_COMMAND = "groupbuy.command.topic";
    public static final String FULFILLMENT_COMMAND = "fulfillment.command.topic";
}
```

建议调整为行为 topic：

```java
public static class MqTopic {
    public static final String ORDER_DELAY_CANCEL = "order.delay.cancel";

    public static final String INVENTORY_CONFIRM = "inventory.confirm";
    public static final String INVENTORY_RELEASE = "inventory.release";
    public static final String INVENTORY_REFUND = "inventory.refund";

    public static final String GROUPBUY_MEMBER_PAID = "groupbuy.member.paid";
    public static final String GROUPBUY_MEMBER_CANCEL = "groupbuy.member.cancel";
    public static final String GROUPBUY_MEMBER_REFUND = "groupbuy.member.refund";
    public static final String GROUPBUY_TEAM_TIMEOUT = "groupbuy.team.timeout";

    public static final String FULFILLMENT_CREATE = "fulfillment.create";
}
```

说明：

```text
1. 库存服务当前已有 inventory.confirm / inventory.release / inventory.refund。
2. 拼团服务建议也按 groupbuy.member.paid / groupbuy.member.cancel / groupbuy.member.refund 等行为 topic 对齐。
3. 如果拼团当前部分消费者仍监听 groupbuy.command.topic，短期需要二选一：
   - 要么 order 继续发 groupbuy.command.topic；
   - 要么 groupbuy consumer 改为行为 topic。
4. 本文推荐 v2.0 最终采用行为 topic。
```

如果你坚持“不改其他服务”，则拼团相关 topic 先保持消费者现状：

```text
groupbuy.member.paid 已经是行为 topic
groupbuy.command.topic 仍用于 cancel/refund
```

但从最终一致规范角度，建议后续也改成行为 topic。

---

## 5. OrderApplicationService 发消息位置调整

### 5.1 cancelOrder

当前：

```java
domainEventPublisher.publish(Constants.MqTopic.INVENTORY_COMMAND, ReleaseInventoryCommandDTO.builder()...build());
```

改为：

```java
domainEventPublisher.publish(Constants.MqTopic.INVENTORY_RELEASE,
        ReleaseInventoryCommandDTO.builder()
                .orderId(order.getId())
                .skuId(order.getSkuId())
                .activityId(order.getActivityId())
                .quantity(order.getQuantity())
                .build());
```

拼团取消成员：

```java
domainEventPublisher.publish(Constants.MqTopic.GROUPBUY_MEMBER_CANCEL,
        CancelGroupMemberCommandDTO.builder()
                .teamMemberId(order.getTeamMemberId())
                .build());
```

如果暂时不改 groupbuy consumer，则这里短期保持：

```java
Constants.MqTopic.GROUPBUY_COMMAND
```

---

### 5.2 handlePaymentSuccess

拼团订单：

当前：

```java
domainEventPublisher.publish(Constants.MqTopic.GROUPBUY_COMMAND, GroupMemberPaidCommandDTO.builder()...build());
```

改为：

```java
domainEventPublisher.publish(Constants.MqTopic.GROUPBUY_MEMBER_PAID,
        GroupMemberPaidCommandDTO.builder()
                .teamMemberId(order.getTeamMemberId())
                .orderId(order.getId())
                .build());
```

普通订单确认库存：

```java
domainEventPublisher.publish(Constants.MqTopic.INVENTORY_CONFIRM,
        ConfirmInventoryCommandDTO.builder()
                .orderId(order.getId())
                .skuId(order.getSkuId())
                .activityId(order.getActivityId())
                .quantity(order.getQuantity())
                .build());
```

普通订单创建履约单：

```java
domainEventPublisher.publish(Constants.MqTopic.FULFILLMENT_CREATE, ...);
```

注意：当前代码使用 `OrderCancelledEvent` 作为履约创建消息 payload，语义不合适。v2.0 如果暂时没有 fulfillment command DTO，可以先保留，但建议后续改为：

```text
CreateFulfillmentCommandDTO / CreateFulfillmentCommand
```

---

### 5.3 handleGroupSuccessForOrder

确认库存：

```java
domainEventPublisher.publish(Constants.MqTopic.INVENTORY_CONFIRM,
        ConfirmInventoryCommandDTO.builder()
                .orderId(order.getId())
                .skuId(order.getSkuId())
                .activityId(order.getActivityId())
                .quantity(order.getQuantity())
                .build());
```

创建履约单：

```java
domainEventPublisher.publish(Constants.MqTopic.FULFILLMENT_CREATE, ...);
```

同样建议后续替换 `OrderCancelledEvent` payload。

---

### 5.4 handleTimeoutCancel

释放库存：

```java
domainEventPublisher.publish(Constants.MqTopic.INVENTORY_RELEASE,
        ReleaseInventoryCommandDTO.builder()
                .orderId(order.getId())
                .skuId(order.getSkuId())
                .activityId(order.getActivityId())
                .quantity(order.getQuantity())
                .build());
```

取消拼团成员：

```java
domainEventPublisher.publish(Constants.MqTopic.GROUPBUY_MEMBER_CANCEL,
        CancelGroupMemberCommandDTO.builder()
                .teamMemberId(order.getTeamMemberId())
                .build());
```

如果暂时不改 groupbuy consumer，则短期保持 `GROUPBUY_COMMAND`。

---

## 6. 库存 DTO 字段说明

由于库存服务 v2.0 已经用 `OrderInventory` 作为订单库存状态表，理论上：

```text
confirm/release/refund 只需要 orderId/refundId。
```

但是 order-service 当前仍然发送：

```text
orderId
skuId
activityId
quantity
```

短期可以保留，便于兼容 DTO。

但要求库存服务侧以本地 `OrderInventory` 为准：

```text
不要信任 MQ 中的 skuId/activityId/quantity。
```

后续通信契约收口时再裁剪 DTO 字段。

---

## 7. OrderDomainService 调整建议

当前 `OrderDomainServiceImpl` 中有一些状态流转没有充分利用 `Order` 聚合根。

例如：

```java
public Order cancelOrder(Long orderId, Long userId) {
    Order order = getOrder(orderId);
    if (!order.getUserId().equals(userId))
        throw new AppException(...);
    if (!order.isCreated())
        throw new AppException(...);

    int updated = orderRepository.casUpdateStatus(orderId, CREATED, CANCELLED);
    if (updated != 1)
        throw new AppException(...);
    order.setStatus(CANCELLED);
    return order;
}
```

建议改为：

```java
public Order cancelOrder(Long orderId, Long userId) {
    Order order = getOrder(orderId);
    order.assertOwner(userId);
    order.cancelByUser();

    int updated = orderRepository.casUpdateStatus(
            orderId,
            Constants.OrderStatus.CREATED,
            order.getStatus());
    if (updated != 1) {
        throw new AppException(ResponseCode.ORDER_STATUS_INVALID.getCode(), "取消失败，状态已变更");
    }
    return order;
}
```

---

## 8. Order 聚合根方法建议

当前 `Order` 已经有：

```text
markPaid
markGroupSuccess
cancel
timeoutRefund
markShipped
markReceived
markRefundApplying
markRefunding
markRefunded
markClosed
```

建议后续改成更明确业务动作：

```text
paySuccess
groupSuccess
cancelByUser
timeoutCancelBeforePaid
timeoutRefundAfterGroupFailed
shipByFulfillment
receiveByUser
applyRefund
startRefunding
refundSuccess
close
assertOwner
```

v2.0 不强制全部改名，但可以先做几个关键方法。

---

## 9. handlePaymentSuccess 调整建议

当前：

```java
Order order = getOrder(orderId);
order.markPaid();
orderRepository.casUpdateStatus(orderId, Constants.OrderStatus.CREATED, order.getStatus());
return orderRepository.findById(orderId);
```

可以保留。

更规范版本：

```java
public Order handlePaymentSuccess(Long orderId) {
    Order order = getOrder(orderId);
    order.paySuccess();

    int updated = orderRepository.casUpdateStatus(
            orderId,
            Constants.OrderStatus.CREATED,
            order.getStatus());
    if (updated != 1) {
        throw new AppException(ResponseCode.ORDER_STATUS_INVALID.getCode(), "支付成功处理失败，状态已变更");
    }
    return order;
}
```

注意：

```text
如果支付成功消息重复消费，当前写法可能抛状态异常。
后续可以让 Order.paySuccess() 支持幂等：已 WAIT_GROUP / WAIT_SHIP 时返回 false。
```

但 v2.0 可以先保持严格状态校验。

---

## 10. handleTeamTimeout 调整建议

当前：

```java
if (order.isCreated()) {
    orderRepository.casUpdateStatus(orderId, CREATED, CANCELLED);
    return CANCELLED;
} else if (order.isWaitGroup()) {
    orderRepository.casUpdateStatus(orderId, WAIT_GROUP, REFUNDING);
    return REFUNDING;
}
return order.getStatus();
```

建议把状态判断放进 `Order`：

```java
public String timeoutByGroupFailed() {
    if (isCreated()) {
        this.status = Constants.OrderStatus.CANCELLED;
        touch();
        return Constants.OrderStatus.CANCELLED;
    }
    if (isWaitGroup()) {
        this.status = Constants.OrderStatus.REFUNDING;
        touch();
        return Constants.OrderStatus.REFUNDING;
    }
    return this.status;
}
```

DomainService：

```java
public String handleTeamTimeout(Long orderId) {
    Order order = getOrder(orderId);
    String oldStatus = order.getStatus();
    String newStatus = order.timeoutByGroupFailed();

    if (oldStatus.equals(newStatus)) {
        return newStatus;
    }

    int updated = orderRepository.casUpdateStatus(orderId, oldStatus, newStatus);
    if (updated != 1) {
        throw new AppException(ResponseCode.ORDER_STATUS_INVALID.getCode(), "团超时处理失败，状态已变更");
    }
    return newStatus;
}
```

---

## 11. ApplicationService 和 DomainService 边界

本次不大改边界。

保持：

```text
ApplicationService：事务、DTO 转换、调用 DomainService、发送 MQ
DomainService：订单领域状态流转、策略选择、资源预留编排
Order 聚合根：订单状态机规则
```

后续如果要更严格，可以把“发送 MQ”也通过 domain event/outbox 进一步收口，但 v2.0 不要求。

---

## 12. 具体修改清单

### 12.1 必改

```text
group-buy-market-order-types/src/main/java/com/github/chenzm77/order/types/common/Constants.java
```

新增行为 topic 常量。

```text
group-buy-market-order-app/src/main/java/com/github/chenzm77/order/app/service/OrderApplicationService.java
```

将发送消息的 topic 从通用 command topic 改为行为 topic。

### 12.2 建议改

```text
group-buy-market-order-domain/src/main/java/com/github/chenzm77/order/domain/order/model/aggregate/Order.java
```

新增更业务化的状态方法，例如：

```text
assertOwner
cancelByUser
paySuccess
timeoutByGroupFailed
```

```text
group-buy-market-order-domain/src/main/java/com/github/chenzm77/order/domain/service/impl/OrderDomainServiceImpl.java
```

让 DomainService 调用 Order 聚合根方法后再 CAS 持久化。

### 12.3 暂不改

```text
其他服务消费者
全局 MQ command/topic/tag 体系
支付/退款/履约服务的完整通信契约
```

---

## 13. 验收标准

完成后应满足：

```text
1. order-service 发送给 inventory 的消息 topic 与 inventory consumer 监听 topic 一致。
2. order-service 发送给 groupbuy 的消息 topic 与 groupbuy consumer 监听 topic 一致，或短期保留现状并在文档中标注。
3. Constants.MqTopic 不再只依赖 INVENTORY_COMMAND / GROUPBUY_COMMAND 这种泛化 topic。
4. cancelOrder / handlePaymentSuccess / handleTeamTimeout 等关键方法更多调用 Order 聚合根状态方法。
5. 不影响当前订单创建、取消、支付、拼团成团、超时取消主链路。
6. 项目编译通过。
```

---

## 14. 最终结论

本次 order-service v2.0 coding 改造是轻量收口，不是重构。

核心是：

```text
1. MQ topic 按下游消费者行为 topic 对齐。
2. OrderDomainService 适度增强对 Order 聚合根状态方法的使用。
```

不需要推翻当前订单模型，也不需要同步大改其他服务。

如果后续要做全局通信契约 v3.0，再统一考虑：

```text
command topic + tag
BaseCommand / BaseEvent
eventId / commandId
幂等表
outbox
全局死信补偿
```
