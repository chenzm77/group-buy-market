package com.github.chenzm77.inventory.domain.service;

import com.github.chenzm77.inventory.domain.orderinventory.model.entity.OrderInventoryItem;
import com.github.chenzm77.inventory.domain.stock.model.aggregate.Stock;

import java.util.List;
import java.util.Map;

/** 负责库存、活动额度和订单预留的本地业务规则。 */
public interface InventoryDomainService {

    /** 单 SKU 库存查询，找不到抛 STOCK_NOT_FOUND。 */
    Stock getStock(Long skuId);

    Stock setSkuStock(Long skuId, Integer totalStock);

    void initializeActivityQuotas(Long activityId, Map<Long, Integer> quotas);

    // ===== TCC 创建链路（orderId 幂等；Confirm/Cancel 走 MQ 决策事件） =====

    /** 按 orderId 原子预留多 SKU 库存；RESERVED/ORDER_CONFIRMED/SOLD 同 fingerprint 幂等，不同冲突。 */
    String tryReserveOrderInventory(Long orderId, Long spuId, Long activityId, List<OrderInventoryItem> items);

    /** 创建 Confirm：RESERVED -> ORDER_CONFIRMED（只改参与状态，不改库存计数）。 */
    void confirmOrderCreation(Long orderId);

    /** 创建 Cancel：无记录插墓碑；RESERVED 释放资源并 CAS 到 CREATION_CANCELLED；后继状态协议冲突。 */
    void cancelOrderCreation(Long orderId);

    /** ConfirmInventory：RESERVED/ORDER_CONFIRMED -> SOLD（locked -> sold）。 */
    void markOrderInventorySold(Long orderId);

    /** ReleaseInventory：RESERVED/ORDER_CONFIRMED -> RELEASED（locked -> available）。 */
    void releaseOrderInventory(Long orderId, String reason);

    /** RefundInventory：SOLD/RESERVED/ORDER_CONFIRMED -> REFUNDED（sold/locked -> available）。 */
    void refundOrderInventory(String refundId, Long orderId);
}
