package com.github.chenzm77.inventory.domain.orderinventory.repository;

import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;

import java.util.List;

/**
 * 订单库存状态仓储接口（TCC 创建链路）。
 */
public interface OrderInventoryRepository {

    OrderInventory findByOrderId(Long orderId);

    /** TCC Try：orderId 行锁读取（参与记录仲裁） */
    OrderInventory findByOrderIdForUpdate(Long orderId);

    void save(OrderInventory orderInventory);

    /** CAS（带 version）：expectedStatus → targetStatus，version=version+1；0 行必须重读分类 */
    int updateStatus(OrderInventory reservation, String expectedStatus);

    /** 对账：长期 RESERVED */
    List<OrderInventory> findReservedForReconcile(long beforeSeconds, Long afterCreateTime, Long afterOrderId, int limit);
}
