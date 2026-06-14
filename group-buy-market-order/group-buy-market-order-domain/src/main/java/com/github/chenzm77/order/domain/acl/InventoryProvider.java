package com.github.chenzm77.order.domain.acl;

/** 库存服务防腐层 */
public interface InventoryProvider {

    /** 下单锁库存，返回扣减记录ID */
    Long lockInventory(String requestId, Long skuId, Long activityId, Integer quantity);

    /** 订单创建后回写扣减成功 */
    void markDeductionSuccess(String requestId, Long orderId);

    /** 释放库存 */
    void releaseInventory(Long orderId, Long skuId, Long activityId, Integer quantity);
}
