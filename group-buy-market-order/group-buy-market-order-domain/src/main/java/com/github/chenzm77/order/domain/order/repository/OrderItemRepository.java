package com.github.chenzm77.order.domain.order.repository;

import com.github.chenzm77.order.domain.order.model.entity.OrderItem;

import java.util.List;

/** 订单明细仓储 */
public interface OrderItemRepository {

    void saveAll(List<OrderItem> items);

    List<OrderItem> findByOrderId(Long orderId);
}
