package com.github.chenzm77.inventory.domain.service;

import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;
import com.github.chenzm77.inventory.domain.stock.model.aggregate.Stock;

public interface StockDomainService {

    /** 查询库存 */
    Stock getStock(Long skuId);

    /**
     * v2.0：下单锁库存。
     * 创建 OrderInventory(LOCK_PROCESSING) + CAS锁SKU库存 + CAS锁活动限额。
     */
    OrderInventory lockInventory(String requestId, Long skuId, Long activityId, Integer quantity);

    /**
     * v2.0：订单创建成功后绑定 orderId。
     * LOCK_PROCESSING → LOCKED，替代旧 markDeductionSuccess。
     */
    void bindOrderInventory(String requestId, Long orderId);

    /**
     * v2.0：支付成功后确认库存。
     * 根据 orderId 查询 OrderInventory，LOCKED → CONFIRMED。
     */
    void confirmInventory(Long orderId);

    /**
     * v2.0：订单取消/超时释放库存。
     * 根据 orderId 查询 OrderInventory，LOCKED → RELEASED。
     */
    void releaseInventory(Long orderId);

    /**
     * v2.0：退款后退回库存。
     * 根据 orderId 查询 OrderInventory，CONFIRMED → REFUNDED。
     */
    void refundInventory(String refundId, Long orderId);

    /**
     * v2.0：幽灵锁单补偿。
     * 扫描 LOCK_PROCESSING 超时记录，释放库存。
     */
    int compensateGhostLocks(long timeoutSeconds);

    /** 撤销预留（订单创建失败/补偿）：LOCK_PROCESSING→COMPENSATED；已绑定 LOCKED→RELEASED */
    void cancelReservation(String requestId, String reason);

    /** 查询预留状态 */
    OrderInventory getOrderInventory(String requestId);
}
