package com.github.chenzm77.inventory.domain.orderinventory.repository;

import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;

import java.util.List;

/**
 * v2.0：订单库存状态仓储接口。
 */
public interface OrderInventoryRepository {

    OrderInventory findByRequestId(String requestId);

    OrderInventory findByOrderId(Long orderId);

    /** TCC Try：orderId 行锁读取（参与记录仲裁） */
    OrderInventory findByOrderIdForUpdate(Long orderId);

    void save(OrderInventory orderInventory);

    /** CAS：expectedStatus → targetStatus，并写入 orderId */
    int bindOrderCas(Long id, Long orderId, String expectedStatus, String targetStatus);

    /** CAS：从 expectedStatus → targetStatus */
    int updateStatusCas(Long id, String expectedStatus, String targetStatus);

    /** CAS（带 version）：expectedStatus → targetStatus，version=version+1；0 行必须重读分类 */
    int updateStatusCasVersion(Long id, String expectedStatus, String targetStatus, Long expectedVersion);

    /** 查询 LOCK_PROCESSING 且超时的记录 */
    List<OrderInventory> findLockProcessingTimeout(long timeoutSeconds);

    /** 对账：长期 RESERVED */
    List<OrderInventory> findReservedForReconcile(long beforeSeconds, int limit);
}
