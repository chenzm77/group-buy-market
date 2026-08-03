package com.github.chenzm77.order.domain.service;

import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.strategy.OrderPlaceContext;

public interface OrderDomainService {

    /** 统一下单（策略模式编排） */
    Order placeOrder(OrderPlaceContext ctx);

    /** 查询订单 */
    Order getOrder(Long orderId);

    /** 取消订单：CAS CREATED→CANCELLED */
    Order cancelOrder(Long orderId, Long userId);

    /** 支付成功推进状态，返回新状态 */
    Order handlePaymentSuccess(Long orderId);

    /** 成团成功推进状态 */
    void handleGroupSuccessForOrder(Long orderId);

    /** 团超时：CREATED→取消 / WAIT_GROUP→退款 */
    String handleTeamTimeout(Long orderId);

    /** 发货 */
    void markShipped(Long orderId);

    /** 到货 */
    void markArrived(Long orderId);

    /** 收货 */
    void markReceived(Long orderId);

    /** 退单申请 */
    void markRefundApplying(Long orderId);

    /** 退款处理中 */
    void markRefunding(Long orderId);

    /** 退款已拒绝 */
    void markRefundRejected(Long orderId);

    /** 已退款 */
    void markRefunded(Long orderId);
}
