package com.github.chenzm77.inventory.app.service;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.inventory.api.dto.*;
import com.github.chenzm77.inventory.app.acl.OrderCreationDecisionProvider;
import com.github.chenzm77.inventory.app.integration.inbound.command.MarkOrderInventorySoldCommandMessage;
import com.github.chenzm77.inventory.app.integration.inbound.command.ReverseOrderInventoryCommandMessage;
import com.github.chenzm77.inventory.app.integration.inbound.command.ReleaseOrderInventoryCommandMessage;
import com.github.chenzm77.inventory.app.integration.inbound.event.OrderCreationAbortedEventMessage;
import com.github.chenzm77.inventory.app.integration.inbound.event.OrderCreationCommittedEventMessage;
import com.github.chenzm77.inventory.domain.activityquota.model.aggregate.ActivityQuota;
import com.github.chenzm77.inventory.domain.activityquota.repository.ActivityQuotaRepository;
import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;
import com.github.chenzm77.inventory.domain.orderinventory.model.entity.OrderInventoryItem;
import com.github.chenzm77.inventory.domain.orderinventory.repository.OrderInventoryRepository;
import com.github.chenzm77.inventory.domain.stock.model.aggregate.Stock;
import com.github.chenzm77.inventory.domain.stock.repository.StockRepository;
import com.github.chenzm77.inventory.domain.stock.service.StockDomainService;
import com.github.chenzm77.inventory.types.enums.ResponseCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** 编排库存用例、组装查询结果，并向 Order 查询创建决策。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryApplicationService {

    private static final int MAX_TRANSACTION_ATTEMPTS = 3;

    private final StockDomainService stockDomainService;
    private final InventoryReservationTransactions reservationTransactions;
    private final OrderCreationDecisionProvider orderCreationDecisionProvider;
    private final StockRepository stockRepository;
    private final ActivityQuotaRepository activityQuotaRepository;
    private final OrderInventoryRepository orderInventoryRepository;

    public StockResponseDTO setSkuStock(SetSkuStockCommandDTO request) {
        Stock stock = stockDomainService.setSkuStock(request == null ? null : request.getSkuId(),
                request == null ? null : request.getTotalStock());
        return StockResponseDTO.builder().skuId(stock.getSkuId()).totalStock(stock.getTotalStock())
                .availableStock(stock.getAvailableStock()).lockedStock(stock.getLockedStock())
                .soldStock(stock.getSoldStock()).unavailableStock(stock.getUnavailableStock()).build();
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

    @Transactional
    public void initializeActivityQuotas(Long activityId, Map<Long, Integer> quotas) {
        if (activityId == null || activityId <= 0 || quotas == null || quotas.isEmpty()
                || quotas.entrySet().stream().anyMatch(entry -> entry.getKey() == null || entry.getKey() <= 0
                        || entry.getValue() == null || entry.getValue() <= 0)) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(),
                    "活动 ID、SKU ID 和活动总额度必须为正数", ResponseCode.INVALID_PARAMETER.getCategory());
        }

        long now = Instant.now().getEpochSecond();
        List<Long> skuIds = quotas.keySet().stream().sorted().toList();
        for (Long skuId : skuIds) {
            int totalQuota = quotas.get(skuId);
            activityQuotaRepository.saveIfAbsent(ActivityQuota.builder()
                    .activityId(activityId).skuId(skuId)
                    .totalQuota(totalQuota).availableQuota(totalQuota).lockedQuota(0).usedQuota(0)
                    .createTime(now).updateTime(now).build());
        }
        Map<Long, Integer> savedTotals = activityQuotaRepository.findByActivityIdAndSkuIds(activityId, skuIds)
                .stream().collect(Collectors.toMap(ActivityQuota::getSkuId, ActivityQuota::getTotalQuota));
        for (Long skuId : skuIds) {
            if (!Objects.equals(savedTotals.get(skuId), quotas.get(skuId))) {
                throw new AppException(ResponseCode.BIZ_KEY_DUPLICATE.getCode(),
                        "SKU 活动额度与本次初始化不一致 skuId=" + skuId,
                        ResponseCode.BIZ_KEY_DUPLICATE.getCategory());
            }
        }
    }

    public StockResponseDTO queryStock(QueryStockRequestDTO request) {
        Stock stock = stockDomainService.getStock(request.getSkuId());
        var response = StockResponseDTO.builder().skuId(stock.getSkuId()).totalStock(stock.getTotalStock())
                .availableStock(stock.getAvailableStock()).lockedStock(stock.getLockedStock()).soldStock(stock.getSoldStock())
                .unavailableStock(stock.getUnavailableStock());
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
        List<OrderInventoryItem> requestedItems = request.getItems() == null ? List.of() : request.getItems().stream()
                .map(item -> item == null ? null : OrderInventoryItem.builder()
                        .skuId(item.getSkuId()).quantity(item.getQuantity()).build())
                .toList();
        OrderInventory reservation = OrderInventory.reserveAsNew(
                request.getOrderId(), request.getSpuId(), request.getActivityId(), requestedItems);
        String status = reserveWithRetry(reservation);
        log.info("event=inventory.try.handled orderId={} status={}", reservation.getOrderId(), status);
        return TryReserveOrderInventoryResponseDTO.builder().orderId(reservation.getOrderId()).status(status).build();
    }

    private String reserveWithRetry(OrderInventory reservation) {
        for (int attempt = 1; ; attempt++) {
            try {
                try {
                    reservationTransactions.reserveOnce(reservation);
                    return reservation.getStatus();
                } catch (InventoryReservationTransactions.ReservationAlreadyExistsException duplicate) {
                    // reserveOnce 的事务已回滚，再锁定并核对已有预留。
                    return reservationTransactions.existingReservationStatus(reservation);
                }
            } catch (PessimisticLockingFailureException lockingFailure) {
                if (attempt >= MAX_TRANSACTION_ATTEMPTS || !isDeadlockRollback(lockingFailure)) {
                    throw lockingFailure;
                }
            }
        }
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
        reservationTransactions.confirmOrderCreation(orderId);
        log.info("event=inventory.creation.confirm.handled orderId={}", orderId);
    }

    /** 创建 Cancel：无记录插墓碑；RESERVED 释放资源并 CAS 到 CREATION_CANCELLED；后继状态协议冲突 */
    public void cancelOrderCreation(OrderCreationAbortedEventMessage message) {
        Long orderId = message.getOrderId();
        cancelOrderCreation(orderId);
        log.info("event=inventory.creation.cancel.handled orderId={}", orderId);
    }

    private void cancelOrderCreation(Long orderId) {
        for (int attempt = 1; ; attempt++) {
            try {
                try {
                    reservationTransactions.insertCancellationTombstone(orderId);
                } catch (InventoryReservationTransactions.ReservationAlreadyExistsException duplicate) {
                    reservationTransactions.cancelExistingReservation(orderId);
                }
                return;
            } catch (PessimisticLockingFailureException lockingFailure) {
                if (attempt >= MAX_TRANSACTION_ATTEMPTS || !isDeadlockRollback(lockingFailure)) {
                    throw lockingFailure;
                }
            }
        }
    }

    // MySQL 已回滚死锁事务。下一次调用事务 Bean 会开启新事务。
    private boolean isDeadlockRollback(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && "40001".equals(sql.getSQLState())) {
                return true;
            }
        }
        return false;
    }

    /** MarkOrderInventorySold：RESERVED/ORDER_CONFIRMED -> SOLD（locked -> sold） */
    public void markOrderInventorySold(MarkOrderInventorySoldCommandMessage message) {
        Long orderId = message.getOrderId();
        reservationTransactions.markOrderInventorySold(orderId);
        log.info("event=inventory.sold.handled orderId={}", orderId);
    }

    /** ReleaseOrderInventory：RESERVED/ORDER_CONFIRMED -> RELEASED（locked -> available） */
    public void releaseOrderInventory(ReleaseOrderInventoryCommandMessage message) {
        Long orderId = message.getOrderId();
        String reason = message.getReason();
        reservationTransactions.releaseOrderInventory(orderId, reason);
        log.info("event=inventory.release.handled orderId={}", orderId);
    }

    /** ReverseOrderInventory：SOLD/RESERVED/ORDER_CONFIRMED -> REFUNDED（sold/locked -> available） */
    public void reverseOrderInventory(ReverseOrderInventoryCommandMessage message) {
        String refundNo = message.getRefundNo();
        Long orderId = message.getOrderId();
        if (message.getRestock() == null) throw new IllegalArgumentException("缺少退货入库决定");
        reservationTransactions.reverseOrderInventory(refundNo, orderId, message.getRestock());
        log.info("event=inventory.refund.handled orderId={} refundNo={}", orderId, refundNo);
    }

    // ===================== 对账用例：扫描长期 RESERVED，按 Order 创建决策 Confirm/Cancel =====================

    /**
     * 对账编排（跨限界上下文）：扫描长期 RESERVED 记录，查 Order 创建决策，分派 Confirm/Cancel。
     * 查询决策属跨上下文编排留在 Application 层；本地 Confirm/Cancel 各自进入事务。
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
            reservationTransactions.confirmOrderCreation(orderId);
        } else if (decision.isAborted()) {
            cancelOrderCreation(orderId);
        } else {
            // TRYING：保留
        }
    }
}
