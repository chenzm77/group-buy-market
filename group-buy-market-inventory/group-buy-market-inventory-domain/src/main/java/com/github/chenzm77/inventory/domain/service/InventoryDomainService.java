package com.github.chenzm77.inventory.domain.service;

import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;
import com.github.chenzm77.inventory.domain.orderinventory.model.command.TryReserveCommand;
import com.github.chenzm77.inventory.domain.orderinventory.model.command.TryReserveResult;
import com.github.chenzm77.inventory.domain.orderinventory.model.view.SaleableInventoryView;
import com.github.chenzm77.inventory.domain.orderinventory.model.view.StockWithQuotaView;
import com.github.chenzm77.inventory.domain.stock.model.aggregate.Stock;

import java.util.List;
import java.util.Map;

/**
 * Inventory 限界上下文的跨聚合领域服务。
 * 承载 OrderInventory、OrderInventoryItem、Stock、ActivityQuota 之间的 TCC 编排与资源协作；
 * 单聚合即可完成的查询（单 SKU 库存）也在此收口，避免 Application 层直接操作仓储。
 *
 * Order 是 TCC 编排者，Inventory 是本地资源参与者；本服务只实现本地资源参与逻辑，
 * 不重新设计 TCC，不新增机制。所有写操作在一个本地事务内，任一 CAS 失败整体回滚。
 */
public interface InventoryDomainService {

    /** 单 SKU 库存查询，找不到抛 STOCK_NOT_FOUND。 */
    Stock getStock(Long skuId);

    Stock setSkuStock(Long skuId, Integer totalStock);

    /** 批量查询可售库存/活动限额（商品详情页）。 */
    List<SaleableInventoryView> batchQuerySaleableInventory(List<Long> skuIds, Long activityId);

    void initializeActivityQuotas(Long activityId, Map<Long, Integer> quotas);

    /** 单 SKU 库存查询，activityId 非空时附活动额度。 */
    StockWithQuotaView queryStockWithQuota(Long skuId, Long activityId);

    /** 对账只读查询（读取 Order 决策用）。 */
    OrderInventory queryOrderInventoryReservation(Long orderId);

    /** 对账扫描：长期 RESERVED 记录（按 create_time 升序 limit）。 */
    List<OrderInventory> findReservedForReconcile(long beforeSeconds, int limit);

    // ===== TCC 创建链路（orderId 幂等；Confirm/Cancel 走 MQ 决策事件） =====

    /** 按 orderId 原子预留多 SKU 库存；RESERVED/ORDER_CONFIRMED/SOLD 同 fingerprint 幂等，不同冲突。 */
    TryReserveResult tryReserveOrderInventory(TryReserveCommand command);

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
