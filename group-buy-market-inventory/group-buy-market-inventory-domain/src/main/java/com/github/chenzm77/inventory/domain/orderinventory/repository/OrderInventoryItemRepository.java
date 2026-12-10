package com.github.chenzm77.inventory.domain.orderinventory.repository;

import com.github.chenzm77.inventory.domain.orderinventory.model.entity.OrderInventoryItem;

import java.util.List;

/** 订单库存明细仓储 */
public interface OrderInventoryItemRepository {

    void saveAll(List<OrderInventoryItem> items);

    List<OrderInventoryItem> findByOrderInventoryId(Long orderInventoryId);

    List<OrderInventoryItem> findByOrderId(Long orderId);
}
