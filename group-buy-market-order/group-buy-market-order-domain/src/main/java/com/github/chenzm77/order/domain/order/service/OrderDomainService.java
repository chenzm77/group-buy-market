package com.github.chenzm77.order.domain.order.service;

import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.order.model.valueobject.OrderStateTransition;

public interface OrderDomainService {

    /** 查询订单 */
    Order getOrder(Long orderId);
    Order getOrderForUpdate(Long orderId);

    /** 用户查询：必须校验归属；内部状态推进仍使用 getOrder。 */
    Order getUserOrder(Long orderId, Long userId);

    /**
     * 取消订单（用户）：CREATED→CANCELLED 首次成功 changed=true，已取消幂等 no-op。
     * 非 CREATED 且未取消时抛异常（不可取消已支付订单）。
     */
    OrderStateTransition cancelOrder(Long orderId, Long userId);

    /** 支付成功：CREATED→WAIT_GROUP/WAIT_SHIP；已推进或更后 no-op；CANCELLED/CREATE_FAILED 抛异常不恢复 */
    OrderStateTransition handlePaymentSuccess(Long orderId);

    /** 成团成功：WAIT_GROUP→WAIT_SHIP；已推进或更后 no-op；仍为 CREATED 抛异常让 TeamSucceeded 重试 */
    OrderStateTransition handleGroupSuccessForOrder(Long orderId);

    /** 团超时：CREATED→CANCELLED / WAIT_GROUP→REFUNDING；其他状态 no-op */
    OrderStateTransition handleTeamTimeout(Long orderId);

    /** 履约已发货（单调投影）：WAIT_SHIP→SHIPPED */
    OrderStateTransition markShipped(Long orderId);

    /** 履约已到货（单调投影）：WAIT_SHIP|SHIPPED→ARRIVED（抗乱序） */
    OrderStateTransition markArrived(Long orderId);

    /** 用户收货：ARRIVED→RECEIVED */
    OrderStateTransition markReceived(Long orderId);

    /** 退款申请（单调投影）：RECEIVED→REFUND_APPLYING */
    OrderStateTransition markRefundApplying(Long orderId);

    /** 退款审批通过（单调投影）：RECEIVED|REFUND_APPLYING→REFUNDING */
    OrderStateTransition markRefunding(Long orderId);

    /** 退款拒绝（单调投影）：RECEIVED|REFUND_APPLYING→REFUND_REJECTED */
    OrderStateTransition markRefundRejected(Long orderId);

    /** 退款成功（单调投影）：RECEIVED|REFUND_APPLYING|REFUNDING→REFUNDED */
    OrderStateTransition markRefunded(Long orderId);
}
