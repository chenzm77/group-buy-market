package com.github.chenzm77.inventory.domain.stock.service;

import com.github.chenzm77.inventory.domain.deduction.model.aggregate.InventoryDeduction;
import com.github.chenzm77.inventory.domain.stock.model.aggregate.Stock;

public interface StockDomainService {

    /** 查询库存 */
    Stock getStock(Long skuId);

    /** 下单锁库存：插入幂等记录 + CAS锁库存 */
    InventoryDeduction lockInventory(String requestId, Long skuId, Long activityId, Integer quantity);

    /** 订单创建成功后回写扣减记录 */
    void markDeductionSuccess(String requestId, Long orderId);

    /** 确认库存：locked → sold */
    void confirmInventory(Long orderId, Long skuId, Long activityId, Integer quantity);

    /** 释放库存：locked → available */
    void releaseInventory(Long orderId, Long skuId, Long activityId, Integer quantity);

    /** 退单退回：sold → available */
    void refundInventory(String refundId, Long orderId, Long skuId, Long activityId, Integer quantity);

    /** 扫描幽灵扣减并补偿 */
    int compensateGhostDeductions(long timeoutSeconds);
}
