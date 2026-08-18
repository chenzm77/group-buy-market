package com.github.chenzm77.inventory.domain.orderinventory.repository;

import com.github.chenzm77.inventory.domain.orderinventory.model.entity.OrderInventoryItem;

import java.util.List;

/** 订单库存明细仓储 */
public interface OrderInventoryItemRepository {

    void save(OrderInventoryItem item);

    List<OrderInventoryItem> findByOrderInventoryId(Long orderInventoryId);

    List<OrderInventoryItem> findByOrderId(Long orderId);
}
