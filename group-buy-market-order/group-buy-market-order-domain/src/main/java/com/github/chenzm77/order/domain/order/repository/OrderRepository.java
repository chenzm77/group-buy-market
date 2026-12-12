package com.github.chenzm77.order.domain.order.repository;

import com.github.chenzm77.order.domain.order.model.aggregate.Order;

import java.util.Collection;
import java.util.List;

public interface OrderRepository {

    Order findByRequestId(String requestId);

    Order findById(Long orderId);
    Order findByIdForUpdate(Long orderId);

    Order findByOrderNo(String orderNo);

    void save(Order order);

    /** 在持有订单行锁的事务内保存系统退款状态。 */
    void saveSystemRefund(Order order);

    List<Long> findExpiredUnpaid(long now, long afterOrderId, int limit);

    List<Order> findFailedSystemRefunds(long afterOrderId, int limit);

    int updateAfterSales(Long orderId, long refundVersion, String status);

    /** CAS 状态转移，返回 affected rows */
    int casUpdateStatus(Long orderId, String fromStatus, String toStatus);

    /** CAS 状态转移（from 多状态）：用于履约/退款单调投影（如到货可接受 WAIT_SHIP|SHIPPED），返回 affected rows */
    int casUpdateStatusIn(Long orderId, Collection<String> fromStatuses, String toStatus);

    List<Order> findUserOrders(Long userId, String filter, Long beforeTime, Long beforeId, int limit);
}
