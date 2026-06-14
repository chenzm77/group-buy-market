package com.github.chenzm77.order.domain.order.repository;

import com.github.chenzm77.order.domain.order.model.aggregate.Order;

public interface OrderRepository {

    Order findByRequestId(String requestId);

    Order findById(Long orderId);

    void save(Order order);

    /** CAS 状态转移，返回 affected rows */
    int casUpdateStatus(Long orderId, String fromStatus, String toStatus);
}
