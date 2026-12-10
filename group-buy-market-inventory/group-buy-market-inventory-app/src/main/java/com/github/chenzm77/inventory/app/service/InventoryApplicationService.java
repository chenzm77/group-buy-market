package com.github.chenzm77.inventory.app.service;

import com.github.chenzm77.inventory.api.dto.*;
import com.github.chenzm77.inventory.app.acl.OrderCreationDecisionProvider;
import com.github.chenzm77.inventory.app.integration.inbound.command.ConfirmInventoryCommandMessage;
import com.github.chenzm77.inventory.app.integration.inbound.command.RefundInventoryCommandMessage;
import com.github.chenzm77.inventory.app.integration.inbound.command.ReleaseInventoryCommandMessage;
import com.github.chenzm77.inventory.app.integration.inbound.event.OrderCreationAbortedEventMessage;
import com.github.chenzm77.inventory.app.integration.inbound.event.OrderCreationCommittedEventMessage;
import com.github.chenzm77.inventory.domain.activityquota.model.aggregate.ActivityQuota;
import com.github.chenzm77.inventory.domain.activityquota.repository.ActivityQuotaRepository;
import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;
import com.github.chenzm77.inventory.domain.orderinventory.model.entity.OrderInventoryItem;
import com.github.chenzm77.inventory.domain.orderinventory.repository.OrderInventoryRepository;
import com.github.chenzm77.inventory.domain.service.InventoryDomainService;
import com.github.chenzm77.inventory.domain.stock.model.aggregate.Stock;
import com.github.chenzm77.inventory.domain.stock.repository.StockRepository;
import jakarta.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 编排库存用例、组装查询结果，并向 Order 查询创建决策。 */
@Slf4j
@Service
public class InventoryApplicationService {

    @Resource
    private InventoryDomainService inventoryDomainService;

    @Resource
    private OrderCreationDecisionProvider orderCreationDecisionProvider;

    @Resource
    private StockRepository stockRepository;

    @Resource
    private ActivityQuotaRepository activityQuotaRepository;

    @Resource
    private OrderInventoryRepository orderInventoryRepository;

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
        if (skuIds == null || skuIds.isEmpty()) {
            return Collections.emptyList();
        }
        Map<Long, Stock> stocks = stockRepository.findBySkuIds(skuIds).stream()
                .collect(Collectors.toMap(Stock::getSkuId, stock -> stock));
        Map<Long, ActivityQuota> quotas = activityId == null ? Collections.emptyMap()
                : activityQuotaRepository.findByActivityIdAndSkuIds(activityId, skuIds).stream()
                        .collect(Collectors.toMap(ActivityQuota::getSkuId, quota -> quota));

        return skuIds.stream().map(skuId -> {
            var response = SaleableInventoryDTO.builder().skuId(skuId).activityId(activityId);
            Stock stock = stocks.get(skuId);
            if (stock != null) {
                response.availableStock(stock.getAvailableStock()).lockedStock(stock.getLockedStock())
                        .soldStock(stock.getSoldStock());
            }
            ActivityQuota quota = quotas.get(skuId);
            if (quota != null) {
                response.availableQuota(quota.getAvailableQuota()).lockedQuota(quota.getLockedQuota())
                        .usedQuota(quota.getUsedQuota());
            }
            return response.build();
        }).collect(Collectors.toList());
    }

    public void initializeActivityQuotas(Long activityId, Map<Long, Integer> quotas) {
        inventoryDomainService.initializeActivityQuotas(activityId, quotas);
    }

    public StockResponseDTO queryStock(QueryStockRequestDTO request) {
        Stock stock = inventoryDomainService.getStock(request.getSkuId());
        var response = StockResponseDTO.builder().skuId(stock.getSkuId()).totalStock(stock.getTotalStock())
                .availableStock(stock.getAvailableStock()).lockedStock(stock.getLockedStock()).soldStock(stock.getSoldStock());
        if (request.getActivityId() != null) {
            ActivityQuota quota = activityQuotaRepository.findByActivityIdAndSkuId(request.getActivityId(), request.getSkuId());
            if (quota != null) {
                response.activityId(quota.getActivityId()).totalQuota(quota.getTotalQuota())
                        .availableQuota(quota.getAvailableQuota()).lockedQuota(quota.getLockedQuota())
                        .usedQuota(quota.getUsedQuota());
            }
        }
        log.debug("event=inventory.query.completed skuId={} activityId={}", request.getSkuId(), request.getActivityId());
        return response.build();
    }

    // ===================== TCC 创建链路（orderId 幂等；Confirm/Cancel 走 MQ 决策事件） =====================

    public TryReserveOrderInventoryResponseDTO tryReserveOrderInventory(TryReserveOrderInventoryRequestDTO request) {
        List<OrderInventoryItem> items = request.getItems() == null ? List.of() : request.getItems().stream()
                .map(item -> item == null ? null : OrderInventoryItem.builder()
                        .orderInventoryId(request.getOrderId()).skuId(item.getSkuId()).quantity(item.getQuantity()).build())
                .toList();
        String status = inventoryDomainService.tryReserveOrderInventory(
                request.getOrderId(), request.getSpuId(), request.getActivityId(), items);
        log.info("event=inventory.try.handled orderId={} status={}", request.getOrderId(), status);
        return TryReserveOrderInventoryResponseDTO.builder().orderId(request.getOrderId()).status(status).build();
    }

    /** 对账只读查询（读取 Order 决策用） */
    public InventoryReservationDTO queryOrderInventoryReservation(Long orderId) {
        OrderInventory oi = orderInventoryRepository.findByOrderId(orderId);
        log.debug("event=inventory.reservation.query orderId={} found={}", orderId, oi != null);
        if (oi == null) {
            return null;
        }
        return InventoryReservationDTO.builder()
                .orderId(oi.getOrderId())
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
    public ReservationScanCursor reconcileReservedOrders(long beforeSeconds, ReservationScanCursor after, int limit) {
        List<OrderInventory> reserved = orderInventoryRepository.findReservedForReconcile(beforeSeconds,
                after == null ? null : after.createTime(), after == null ? null : after.orderId(), limit);
        for (OrderInventory reservation : reserved) {
            try {
                reconcileOne(reservation);
            } catch (RuntimeException error) {
                log.warn("Inventory reconciliation failed orderId={}", reservation.getOrderId(), error);
            }
        }
        if (reserved.size() < limit) {
            return null;
        }
        OrderInventory last = reserved.getLast();
        return new ReservationScanCursor(last.getCreateTime(), last.getOrderId());
    }

    private void reconcileOne(OrderInventory oi) {
        Long orderId = oi.getOrderId();
        OrderCreationDecisionProvider.OrderCreationDecision decision = orderCreationDecisionProvider.query(orderId);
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
}
