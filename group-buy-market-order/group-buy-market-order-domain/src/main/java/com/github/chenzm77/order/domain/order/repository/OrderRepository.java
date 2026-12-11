package com.github.chenzm77.order.domain.order.repository;

import com.github.chenzm77.order.domain.order.model.aggregate.Order;

import java.util.Collection;

public interface OrderRepository {

    Order findByRequestId(String requestId);

    Order findById(Long orderId);
    Order findByIdForUpdate(Long orderId);

    Order findByOrderNo(String orderNo);

    void save(Order order);

    int updateAfterSales(Long orderId, long refundVersion, String status);

    /** CAS 状态转移，返回 affected rows */
    int casUpdateStatus(Long orderId, String fromStatus, String toStatus);

    /** CAS 状态转移（from 多状态）：用于履约/退款单调投影（如到货可接受 WAIT_SHIP|SHIPPED），返回 affected rows */
    int casUpdateStatusIn(Long orderId, Collection<String> fromStatuses, String toStatus);
}
