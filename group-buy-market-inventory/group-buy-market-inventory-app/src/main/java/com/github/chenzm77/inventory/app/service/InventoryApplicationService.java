package com.github.chenzm77.inventory.app.service;

import com.github.chenzm77.inventory.domain.acl.OrderCreationDecisionProvider;
import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;
import com.github.chenzm77.inventory.domain.orderinventory.model.command.TryReserveCommand;
import com.github.chenzm77.inventory.domain.orderinventory.model.command.TryReserveResult;
import com.github.chenzm77.inventory.domain.orderinventory.model.view.SaleableInventoryView;
import com.github.chenzm77.inventory.domain.orderinventory.model.view.StockWithQuotaView;
import com.github.chenzm77.inventory.domain.service.InventoryDomainService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Inventory 应用服务：薄门面。
 * 只负责用例调用与跨限界上下文的 ACL 编排（对账查 Order 创建决策）；RPC DTO 由入口层转换。
 * 上下文内部的跨聚合编排（OrderInventory/Stock/ActivityQuota）下沉到 InventoryDomainService。
 * 复用领域命令与查询视图，事务边界仍由 Domain Service 管理。
 */
@Slf4j
@Service
public class InventoryApplicationService {

    @Resource
    private InventoryDomainService inventoryDomainService;

    @Resource
    private OrderCreationDecisionProvider orderCreationDecisionProvider;

    public List<SaleableInventoryView> batchQuerySaleableInventory(List<Long> skuIds, Long activityId) {
        log.debug("event=inventory.query.batch requestedCount={} activityId={}",
                skuIds == null ? 0 : skuIds.size(), activityId);
        return inventoryDomainService.batchQuerySaleableInventory(skuIds, activityId);
    }

    public StockWithQuotaView queryStock(Long skuId, Long activityId) {
        StockWithQuotaView view = inventoryDomainService.queryStockWithQuota(skuId, activityId);
        log.debug("event=inventory.query.completed skuId={} activityId={}", skuId, activityId);
        return view;
    }

    // ===================== TCC 创建链路（orderId 幂等；Confirm/Cancel 走 MQ 决策事件） =====================

    /** 按 orderId 原子预留多 SKU 库存；委托 Domain Service 编排，DTO ↔ Command 转换。 */
    public TryReserveResult tryReserveOrderInventory(TryReserveCommand command) {
        TryReserveResult result = inventoryDomainService.tryReserveOrderInventory(command);
        log.info("event=inventory.try.handled orderId={} status={}", result.getOrderId(), result.getStatus());
        return result;
    }

    /** 对账只读查询（读取 Order 决策用） */
    public OrderInventory queryOrderInventoryReservation(Long orderId) {
        OrderInventory oi = inventoryDomainService.queryOrderInventoryReservation(orderId);
        log.debug("event=inventory.reservation.query orderId={} found={}", orderId, oi != null);
        return oi;
    }

    /** 创建 Confirm：RESERVED -> ORDER_CONFIRMED（只改参与状态，不改库存计数） */
    public void confirmOrderCreation(Long orderId) {
        inventoryDomainService.confirmOrderCreation(orderId);
        log.info("event=inventory.creation.confirm.handled orderId={}", orderId);
    }

    /** 创建 Cancel：无记录插墓碑；RESERVED 释放资源并 CAS 到 CREATION_CANCELLED；后继状态协议冲突 */
    public void cancelOrderCreation(Long orderId) {
        inventoryDomainService.cancelOrderCreation(orderId);
        log.info("event=inventory.creation.cancel.handled orderId={}", orderId);
    }

    /** ConfirmInventory v2：RESERVED/ORDER_CONFIRMED -> SOLD（locked -> sold） */
    public void markOrderInventorySold(Long orderId) {
        inventoryDomainService.markOrderInventorySold(orderId);
        log.info("event=inventory.sold.handled orderId={}", orderId);
    }

    /** ReleaseInventory v2：RESERVED/ORDER_CONFIRMED -> RELEASED（locked -> available） */
    public void releaseOrderInventory(Long orderId, String reason) {
        inventoryDomainService.releaseOrderInventory(orderId, reason);
        log.info("event=inventory.release.handled orderId={}", orderId);
    }

    /** RefundInventory v2：SOLD/RESERVED/ORDER_CONFIRMED -> REFUNDED（sold/locked -> available） */
    public void refundOrderInventory(String refundId, Long orderId) {
        inventoryDomainService.refundOrderInventory(refundId, orderId);
        log.info("event=inventory.refund.handled orderId={} refundId={}", orderId, refundId);
    }

    // ===================== 对账用例：扫描长期 RESERVED，按 Order 创建决策 Confirm/Cancel =====================

    /**
     * 对账编排（跨限界上下文）：扫描长期 RESERVED 记录，查 Order 创建决策，分派 Confirm/Cancel。
     * 查询决策属跨上下文编排留在 Application 层；具体 Confirm/Cancel 委托 Domain Service。
     * 不按本地年龄盲目释放：Order 不可用/找不到/TRYING 时保留。
     */
    public void reconcileReservedOrders(long beforeSeconds, int limit) {
        List<OrderInventory> reserved;
        try {
            reserved = inventoryDomainService.findReservedForReconcile(beforeSeconds, limit);
        } catch (Exception e) {
            log.error("reconcileReservedOrders scan failed", e);
            return;
        }
        for (OrderInventory oi : reserved) {
            reconcileOne(oi);
        }
    }

    private void reconcileOne(OrderInventory oi) {
        Long orderId = oi.getOrderId();
        OrderCreationDecisionProvider.OrderCreationDecision decision;
        try {
            decision = orderCreationDecisionProvider.query(orderId);
        } catch (Exception e) {
            log.warn("Order decision query failed, keep reserved orderId={}", orderId, e);
            return; // RPC 失败：保留，下次再查
        }
        if (!decision.isFound()) {
            log.warn("Order decision not found, keep reserved orderId={} (no blind release)", orderId);
            return;
        }
        if (decision.isCommitted()) {
            inventoryDomainService.confirmOrderCreation(orderId);
        } else if (decision.isAborted()) {
            inventoryDomainService.cancelOrderCreation(orderId);
        } else {
            // TRYING：保留
        }
    }

    // ===================== DTO 转换 =====================
}
