package com.github.chenzm77.order.domain.service;

import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.strategy.OrderPlaceContext;

public interface OrderDomainService {
    /** 统一下单（策略模式编排） */
    Order placeOrder(OrderPlaceContext ctx);
    /** 查询订单 */
    Order getOrder(Long orderId);
    /** 取消订单 */
    void cancelOrder(Long orderId, Long userId);
    /** 支付成功 */
    Order handlePaymentSuccess(Long orderId);
    /** 成团成功 */
    Order handleGroupSuccess(Long teamId);
    /** 团超时处理单个订单 */
    void handleTeamTimeout(Long orderId);
    /** 发货/收货 */
    void markShipped(Long orderId);
    void markReceived(Long orderId);
    /** 退单状态 */
    void markRefundApplying(Long orderId);
    void markRefunding(Long orderId);
    void markRefunded(Long orderId);
}
