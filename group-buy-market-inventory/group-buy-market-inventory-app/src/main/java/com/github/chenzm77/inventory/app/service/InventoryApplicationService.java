package com.github.chenzm77.inventory.app.service;

import com.github.chenzm77.inventory.api.dto.*;
import com.github.chenzm77.inventory.app.integration.inbound.command.ConfirmInventoryCommandMessage;
import com.github.chenzm77.inventory.app.integration.inbound.command.RefundInventoryCommandMessage;
import com.github.chenzm77.inventory.app.integration.inbound.command.ReleaseInventoryCommandMessage;
import com.github.chenzm77.inventory.app.integration.inbound.event.OrderCreationAbortedEventMessage;
import com.github.chenzm77.inventory.app.integration.inbound.event.OrderCreationCommittedEventMessage;
import com.github.chenzm77.inventory.domain.acl.OrderCreationDecisionProvider;
import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;
import com.github.chenzm77.inventory.domain.orderinventory.model.command.TryReserveCommand;
import com.github.chenzm77.inventory.domain.orderinventory.model.command.TryReserveItem;
import com.github.chenzm77.inventory.domain.orderinventory.model.command.TryReserveResult;
import com.github.chenzm77.inventory.domain.orderinventory.model.view.SaleableInventoryView;
import com.github.chenzm77.inventory.domain.orderinventory.model.view.StockWithQuotaView;
import com.github.chenzm77.inventory.domain.service.InventoryDomainService;
import com.github.chenzm77.inventory.domain.stock.model.aggregate.Stock;
import jakarta.annotation.Resource;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Inventory 应用服务：薄门面。
 * 只负责 DTO/领域对象转换、用例调用，以及跨限界上下文的 ACL 编排（对账查 Order 创建决策）。
 * 上下文内部的跨聚合编排（OrderInventory/Stock/ActivityQuota）下沉到 InventoryDomainService。
 * RPC 接收 DTO、MQ 接收本地 Message；事务边界随领域编排下沉至 Domain Service。
 */
@Slf4j
@Service
public class InventoryApplicationService {

    @Resource
    private InventoryDomainService inventoryDomainService;

    @Resource
    private OrderCreationDecisionProvider orderCreationDecisionProvider;

    public StockResponseDTO setSkuStock(SetSkuStockCommandDTO request) {
        Stock stock = inventoryDomainService.setSkuStock(request == null ? null : request.getSkuId(),
                request == null ? null : request.getTotalStock());
        return StockResponseDTO.builder().skuId(stock.getSkuId()).totalStock(stock.getTotalStock())
                .availableStock(stock.getAvailableStock()).lockedStock(stock.getLockedStock())
                .soldStock(stock.getSoldStock()).build();
    }

    public List<SaleableInventoryDTO> batchQuerySaleableInventory(List<Long> skuIds, Long activityId) {
        log.debug("event=inventory.query.batch requestedCount={} activityId={}",
                skuIds == null ? 0 : skuIds.size(), activityId);
        return inventoryDomainService.batchQuerySaleableInventory(skuIds, activityId).stream()
                .map(this::toSaleableInventoryDTO)
                .collect(Collectors.toList());
    }

    public void initializeActivityQuotas(Long activityId, Map<Long, Integer> quotas) {
        inventoryDomainService.initializeActivityQuotas(activityId, quotas);
    }

    public StockResponseDTO queryStock(QueryStockRequestDTO request) {
        StockWithQuotaView view = inventoryDomainService.queryStockWithQuota(request.getSkuId(), request.getActivityId());
        log.debug("event=inventory.query.completed skuId={} activityId={}", request.getSkuId(), request.getActivityId());
        return StockResponseDTO.builder()
                .skuId(view.getSkuId())
                .totalStock(view.getTotalStock())
                .availableStock(view.getAvailableStock())
                .lockedStock(view.getLockedStock())
                .soldStock(view.getSoldStock())
                .activityId(view.getActivityId())
                .totalQuota(view.getTotalQuota())
                .availableQuota(view.getAvailableQuota())
                .lockedQuota(view.getLockedQuota())
                .usedQuota(view.getUsedQuota())
                .build();
    }

    // ===================== TCC 创建链路（orderId 幂等；Confirm/Cancel 走 MQ 决策事件） =====================

    /** 按 orderId 原子预留多 SKU 库存；委托 Domain Service 编排，DTO ↔ Command 转换。 */
    public TryReserveOrderInventoryResponseDTO tryReserveOrderInventory(TryReserveOrderInventoryRequestDTO request) {
        TryReserveCommand command = TryReserveCommand.builder()
                .orderId(request.getOrderId())
                .spuId(request.getSpuId())
                .activityId(request.getActivityId())
                .items(request.getItems() == null ? null : request.getItems().stream()
                        .map(i -> TryReserveItem.builder()
                                .skuId(i.getSkuId()).quantity(i.getQuantity()).build())
                        .collect(Collectors.toList()))
                .build();
        TryReserveResult result = inventoryDomainService.tryReserveOrderInventory(command);
        log.info("event=inventory.try.handled orderId={} status={}", result.getOrderId(), result.getStatus());
        return TryReserveOrderInventoryResponseDTO.builder()
                .orderId(result.getOrderId()).status(result.getStatus()).build();
    }

    /** 对账只读查询（读取 Order 决策用） */
    public InventoryReservationDTO queryOrderInventoryReservation(Long orderId) {
        OrderInventory oi = inventoryDomainService.queryOrderInventoryReservation(orderId);
        log.debug("event=inventory.reservation.query orderId={} found={}", orderId, oi != null);
        if (oi == null) {
            return null;
        }
        return InventoryReservationDTO.builder()
                .requestId(oi.getRequestId()).orderId(oi.getOrderId())
                .activityId(oi.getActivityId()).status(oi.getStatus()).build();
    }

    /** 创建 Confirm：RESERVED -> ORDER_CONFIRMED（只改参与状态，不改库存计数） */
    public void confirmOrderCreation(OrderCreationCommittedEventMessage message) {
        Long orderId = message.getOrderId();
        inventoryDomainService.confirmOrderCreation(orderId);
        log.info("event=inventory.creation.confirm.handled orderId={}", orderId);
    }

    /** 创建 Cancel：无记录插墓碑；RESERVED 释放资源并 CAS 到 CREATION_CANCELLED；后继状态协议冲突 */
    public void cancelOrderCreation(OrderCreationAbortedEventMessage message) {
        Long orderId = message.getOrderId();
        inventoryDomainService.cancelOrderCreation(orderId);
        log.info("event=inventory.creation.cancel.handled orderId={}", orderId);
    }

    /** ConfirmInventory：RESERVED/ORDER_CONFIRMED -> SOLD（locked -> sold） */
    public void markOrderInventorySold(ConfirmInventoryCommandMessage message) {
        Long orderId = message.getOrderId();
        inventoryDomainService.markOrderInventorySold(orderId);
        log.info("event=inventory.sold.handled orderId={}", orderId);
    }

    /** ReleaseInventory：RESERVED/ORDER_CONFIRMED -> RELEASED（locked -> available） */
    public void releaseOrderInventory(ReleaseInventoryCommandMessage message) {
        Long orderId = message.getOrderId();
        String reason = message.getReason();
        inventoryDomainService.releaseOrderInventory(orderId, reason);
        log.info("event=inventory.release.handled orderId={}", orderId);
    }

    /** RefundInventory：SOLD/RESERVED/ORDER_CONFIRMED -> REFUNDED（sold/locked -> available） */
    public void refundOrderInventory(RefundInventoryCommandMessage message) {
        String refundId = message.getRefundId();
        Long orderId = message.getOrderId();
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

    private SaleableInventoryDTO toSaleableInventoryDTO(SaleableInventoryView v) {
        return SaleableInventoryDTO.builder()
                .skuId(v.getSkuId())
                .availableStock(v.getAvailableStock())
                .lockedStock(v.getLockedStock())
                .soldStock(v.getSoldStock())
                .activityId(v.getActivityId())
                .availableQuota(v.getAvailableQuota())
                .lockedQuota(v.getLockedQuota())
                .usedQuota(v.getUsedQuota())
                .build();
    }
}
