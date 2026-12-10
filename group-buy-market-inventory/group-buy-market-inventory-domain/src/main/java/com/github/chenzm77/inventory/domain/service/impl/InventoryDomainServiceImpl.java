package com.github.chenzm77.inventory.domain.service.impl;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.inventory.domain.activityquota.model.aggregate.ActivityQuota;
import com.github.chenzm77.inventory.domain.activityquota.repository.ActivityQuotaRepository;
import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;
import com.github.chenzm77.inventory.domain.orderinventory.model.entity.OrderInventoryItem;
import com.github.chenzm77.inventory.domain.orderinventory.repository.OrderInventoryItemRepository;
import com.github.chenzm77.inventory.domain.orderinventory.repository.OrderInventoryRepository;
import com.github.chenzm77.inventory.domain.service.InventoryDomainService;
import com.github.chenzm77.inventory.domain.stock.model.aggregate.Stock;
import com.github.chenzm77.inventory.domain.stock.repository.StockRepository;
import com.github.chenzm77.inventory.types.common.Constants;
import com.github.chenzm77.inventory.types.enums.ResponseCode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Inventory 限界上下文跨聚合领域服务实现。
 * 承载 OrderInventory + Stock + ActivityQuota 的 TCC 编排；事务边界随编排下沉至此。
 */
@Service
public class InventoryDomainServiceImpl implements InventoryDomainService {

    private static final int MAX_TRANSACTION_ATTEMPTS = 3;
    private final TransactionTemplate reservationTransaction;

    public InventoryDomainServiceImpl(PlatformTransactionManager transactionManager) {
        reservationTransaction = new TransactionTemplate(transactionManager);
        reservationTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Resource
    private OrderInventoryRepository orderInventoryRepository;

    @Resource
    private OrderInventoryItemRepository orderInventoryItemRepository;

    @Resource
    private StockRepository stockRepository;

    @Resource
    private ActivityQuotaRepository activityQuotaRepository;

    @Override
    public Stock getStock(Long skuId) {
        Stock stock = stockRepository.findBySkuId(skuId);
        if (stock == null) {
            throw new AppException(
                    ResponseCode.STOCK_NOT_FOUND.getCode(),
                    ResponseCode.STOCK_NOT_FOUND.getInfo(),
                    ResponseCode.STOCK_NOT_FOUND.getCategory());
        }
        return stock;
    }

    @Override
    @Transactional
    public Stock setSkuStock(Long skuId, Integer totalStock) {
        if (skuId == null || skuId <= 0 || totalStock == null || totalStock < 0) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "SKU ID 必须为正数，库存总量不能为负数",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }
        stockRepository.setTotalStock(skuId, totalStock, java.time.Instant.now().getEpochSecond());
        Stock stock = getStock(skuId);
        if (totalStock < (long) stock.getLockedStock() + stock.getSoldStock()) {
            throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), "库存总量不能小于已锁定和已售数量之和",
                    ResponseCode.STOCK_INSUFFICIENT.getCategory());
        }
        return stock;
    }

    @Override
    @Transactional
    public void initializeActivityQuotas(Long activityId, Map<Long, Integer> quotas) {
        if (activityId == null || activityId <= 0 || quotas == null || quotas.isEmpty()
                || quotas.entrySet().stream().anyMatch(entry -> entry.getKey() == null || entry.getKey() <= 0
                        || entry.getValue() == null || entry.getValue() <= 0)) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(),
                    "活动 ID、SKU ID 和活动总额度必须为正数", ResponseCode.INVALID_PARAMETER.getCategory());
        }

        long now = java.time.Instant.now().getEpochSecond();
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

    // ===================== TCC 创建链路（orderId 幂等；Confirm/Cancel 走 MQ 决策事件） =====================

    /** 按 orderId 原子预留多 SKU 库存；RESERVED/ORDER_CONFIRMED/SOLD 同 fingerprint 幂等，不同冲突 */
    @Override
    public String tryReserveOrderInventory(Long orderId, Long spuId, Long activityId, List<OrderInventoryItem> requestedItems) {
        if (orderId == null || requestedItems == null || requestedItems.isEmpty()) {
            throw new AppException(
                    ResponseCode.INVALID_PARAMETER.getCode(),
                    "orderId 与 items 必填",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }
        List<OrderInventoryItem> items = normalizeItems(orderId, requestedItems);
        String fingerprint = inventoryFingerprint(spuId, activityId, items);

        OrderInventory reservation = new OrderInventory();
        reservation.reserveAsNew(orderId, spuId, activityId, fingerprint);
        boolean inserted = insertReservation(reservation,
                () -> reserveResources(activityId, items));
        if (inserted) {
            return reservation.getStatus();
        }
        return runReservationTransaction(tx -> existingReservationStatus(orderId, fingerprint));
    }

    private String existingReservationStatus(Long orderId, String fingerprint) {
        OrderInventory existing = requireByOrderId(orderId);
        if (existing.isCreationCancelled()) {
            throw new AppException(
                    ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                    "订单创建已取消（墓碑），拒绝迟到 Try orderId=" + orderId,
                    ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCategory());
        }
        if (!Objects.equals(existing.getResourceFingerprint(), fingerprint)) {
            throw new AppException(
                    ResponseCode.INVENTORY_RESERVATION_CONFLICT.getCode(),
                    "同一 orderId 不同 fingerprint orderId=" + orderId,
                    ResponseCode.INVENTORY_RESERVATION_CONFLICT.getCategory());
        }
        if (!existing.isReserved() && !existing.isOrderConfirmed() && !existing.isSold()) {
            throw new AppException(
                    ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                    "库存资源已进入不可重试状态 " + existing.getStatus()
                            + " orderId=" + orderId,
                    ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCategory());
        }
        return existing.getStatus();
    }

    private void reserveResources(Long activityId, List<OrderInventoryItem> items) {
        // 按 skuId 升序逐条 CAS lockStock；activityId 非空时逐项 CAS lockQuota；任一失败整体回滚
        for (OrderInventoryItem item : items) {
            int stockUpdated = stockRepository.lockStock(item.getSkuId(), item.getQuantity());
            if (stockUpdated != 1) {
                throw new AppException(
                        ResponseCode.STOCK_INSUFFICIENT.getCode(),
                        ResponseCode.STOCK_INSUFFICIENT.getInfo() + " skuId=" + item.getSkuId(),
                        ResponseCode.STOCK_INSUFFICIENT.getCategory());
            }
            if (activityId != null) {
                int quotaUpdated = activityQuotaRepository.lockQuota(activityId, item.getSkuId(), item.getQuantity());
                if (quotaUpdated != 1) {
                    throw new AppException(
                            ResponseCode.QUOTA_INSUFFICIENT.getCode(),
                            ResponseCode.QUOTA_INSUFFICIENT.getInfo() + " skuId=" + item.getSkuId(),
                            ResponseCode.QUOTA_INSUFFICIENT.getCategory());
                }
            }
        }

        orderInventoryItemRepository.saveAll(items);
    }

    /** 创建 Confirm：RESERVED -> ORDER_CONFIRMED（只改参与状态，不改库存计数） */
    @Transactional
    @Override
    public void confirmOrderCreation(Long orderId) {
        OrderInventory oi = requireReserved(orderId, true);
        if (!oi.markCreationConfirmed()) {
            return; // 幂等或后继 no-op
        }
        int updated = orderInventoryRepository.updateStatus(oi, Constants.OrderInventoryStatus.RESERVED);
        if (updated != 1) {
            OrderInventory latest = orderInventoryRepository.findByOrderId(orderId);
            if (latest != null && (latest.isOrderConfirmed() || latest.isSold()
                    || latest.isReleased() || latest.isRefunded())) {
                return; // 后继状态已到达，no-op
            }
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "创建 Confirm CAS 失败 orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
    }

    /** 创建 Cancel：无记录插墓碑；RESERVED 释放资源并 CAS 到 CREATION_CANCELLED；后继状态协议冲突 */
    @Override
    public void cancelOrderCreation(Long orderId) {
        OrderInventory tombstone = OrderInventory.createCancelledTombstone(orderId, "ORDER_CREATION_ABORTED");
        if (!insertReservation(tombstone, () -> {})) {
            runReservationTransaction(tx -> {
                cancelExistingReservation(orderId);
                return null;
            });
        }
    }

    private void cancelExistingReservation(Long orderId) {
        OrderInventory oi = requireByOrderId(orderId);
        if (oi.isCreationCancelled()) {
            return; // 幂等
        }
        if (oi.isOrderConfirmed() || oi.isSold() || oi.isReleased() || oi.isRefunded()) {
            throw new AppException(
                    ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                    "订单已确认/售出/释放/退款，不能按创建失败释放 orderId=" + orderId,
                    ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCategory());
        }
        if (!oi.isReserved()) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "只有 RESERVED 可创建 Cancel orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
        oi.markCreationCancelled("ORDER_CREATION_ABORTED");
        releaseReservedResources(oi);
        int updated = orderInventoryRepository.updateStatus(oi, Constants.OrderInventoryStatus.RESERVED);
        if (updated != 1) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "创建 Cancel CAS 失败 orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
    }

    /** ConfirmInventory：RESERVED/ORDER_CONFIRMED -> SOLD（locked -> sold） */
    @Transactional
    @Override
    public void markOrderInventorySold(Long orderId) {
        OrderInventory oi = requireByOrderId(orderId);
        String fromStatus = oi.getStatus();
        if (!oi.markOrderSold()) {
            return; // 幂等
        }
        for (OrderInventoryItem item : loadItems(oi)) {
            int updated = stockRepository.confirmStock(item.getSkuId(), item.getQuantity());
            if (updated != 1) {
                throw new AppException(
                        ResponseCode.STOCK_INSUFFICIENT.getCode(),
                        "卖出库存失败 skuId=" + item.getSkuId(),
                        ResponseCode.STOCK_INSUFFICIENT.getCategory());
            }
            if (oi.getActivityId() != null) {
                int quotaUpdated = activityQuotaRepository.confirmQuota(
                        oi.getActivityId(), item.getSkuId(), item.getQuantity());
                if (quotaUpdated != 1) {
                    throw new AppException(
                            ResponseCode.QUOTA_INSUFFICIENT.getCode(),
                            "确认活动额度失败 skuId=" + item.getSkuId(),
                            ResponseCode.QUOTA_INSUFFICIENT.getCategory());
                }
            }
        }
        int updated = orderInventoryRepository.updateStatus(oi, fromStatus);
        if (updated != 1) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "卖出库存 CAS 失败 orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
    }

    /** ReleaseInventory：RESERVED/ORDER_CONFIRMED -> RELEASED（locked -> available） */
    @Transactional
    @Override
    public void releaseOrderInventory(Long orderId, String reason) {
        OrderInventory oi = orderInventoryRepository.findByOrderIdForUpdate(orderId);
        if (oi == null) {
            return; // 找不到记录，幂等忽略
        }
        if (oi.isReleased()) {
            return; // 幂等
        }
        if (oi.isSold() || oi.isRefunded() || oi.isCreationCancelled()) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "SOLD/REFUNDED/CREATION_CANCELLED 不能按释放处理 orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
        String fromStatus = oi.getStatus();
        if (!oi.release(reason)) {
            return;
        }
        releaseReservedResources(oi);
        int updated = orderInventoryRepository.updateStatus(oi, fromStatus);
        if (updated != 1) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "释放库存 CAS 失败 orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
    }

    /** RefundInventory：SOLD/RESERVED/ORDER_CONFIRMED -> REFUNDED（sold/locked -> available） */
    @Transactional
    @Override
    public void refundOrderInventory(String refundId, Long orderId) {
        OrderInventory oi = orderInventoryRepository.findByOrderIdForUpdate(orderId);
        if (oi == null) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_NOT_FOUND.getCode(),
                    "orderId=" + orderId + " 对应的订单库存记录不存在",
                    ResponseCode.ORDER_INVENTORY_NOT_FOUND.getCategory());
        }
        if (oi.isRefunded()) {
            if (Objects.equals(oi.getRefundId(), refundId)) {
                return; // 幂等
            }
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "已退款，重复退款 refundId 不一致 orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
        boolean sold = oi.isSold();
        String fromStatus = oi.getStatus();
        if (!oi.refund(refundId)) {
            return;
        }
        for (OrderInventoryItem item : loadItems(oi)) {
            int updated = sold ? stockRepository.refundStock(item.getSkuId(), item.getQuantity())
                    : stockRepository.releaseStock(item.getSkuId(), item.getQuantity());
            if (updated != 1) {
                throw new AppException(
                        ResponseCode.STOCK_INSUFFICIENT.getCode(),
                        "退回库存失败 skuId=" + item.getSkuId(),
                        ResponseCode.STOCK_INSUFFICIENT.getCategory());
            }
            if (oi.getActivityId() != null) {
                if (sold) {
                    int quotaUpdated = activityQuotaRepository.refundQuota(
                            oi.getActivityId(), item.getSkuId(), item.getQuantity());
                    if (quotaUpdated != 1) {
                        throw new AppException(
                                ResponseCode.QUOTA_INSUFFICIENT.getCode(),
                                "退款活动额度失败 skuId=" + item.getSkuId(),
                                ResponseCode.QUOTA_INSUFFICIENT.getCategory());
                    }
                } else {
                    int quotaUpdated = activityQuotaRepository.releaseQuota(
                            oi.getActivityId(), item.getSkuId(), item.getQuantity());
                    if (quotaUpdated != 1) {
                        throw new AppException(
                                ResponseCode.QUOTA_INSUFFICIENT.getCode(),
                                "释放活动额度失败 skuId=" + item.getSkuId(),
                                ResponseCode.QUOTA_INSUFFICIENT.getCategory());
                    }
                }
            }
        }
        int updated = orderInventoryRepository.updateStatus(oi, fromStatus);
        if (updated != 1) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "退款库存 CAS 失败 orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
    }

    // ===================== 内部工具 =====================

    // 只识别预留主表的主键冲突。明细插入或库存更新失败时，整次 Try 回滚。
    private boolean insertReservation(OrderInventory reservation, Runnable afterInsert) {
        return runReservationTransaction(tx -> {
            try {
                orderInventoryRepository.save(reservation);
            } catch (DuplicateKeyException duplicateOrderId) {
                tx.setRollbackOnly();
                return false;
            }
            afterInsert.run();
            return true;
        });
    }

    // 每次重试开启独立事务。MySQL 死锁回滚的事务使用 SQLState 40001。
    private <T> T runReservationTransaction(TransactionCallback<T> operation) {
        for (int attempt = 1; ; attempt++) {
            try {
                return reservationTransaction.execute(operation);
            } catch (PessimisticLockingFailureException lockFailure) {
                if (attempt >= MAX_TRANSACTION_ATTEMPTS || !isDeadlockRollback(lockFailure)) {
                    throw lockFailure;
                }
            }
        }
    }

    private boolean isDeadlockRollback(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof java.sql.SQLException sql && "40001".equals(sql.getSQLState())) {
                return true;
            }
        }
        return false;
    }

    private OrderInventory requireReserved(Long orderId, boolean throwIfMissing) {
        OrderInventory oi = orderInventoryRepository.findByOrderIdForUpdate(orderId);
        if (oi == null) {
            if (throwIfMissing) {
                throw new AppException(
                        ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                        "无订单库存参与记录，创建决策协议错误 orderId=" + orderId,
                        ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCategory());
            }
            return null;
        }
        return oi;
    }

    private OrderInventory requireByOrderId(Long orderId) {
        OrderInventory oi = orderInventoryRepository.findByOrderIdForUpdate(orderId);
        if (oi == null) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_NOT_FOUND.getCode(),
                    "orderId=" + orderId + " 对应的订单库存记录不存在",
                    ResponseCode.ORDER_INVENTORY_NOT_FOUND.getCategory());
        }
        return oi;
    }

    private List<OrderInventoryItem> loadItems(OrderInventory oi) {
        if (oi.getItems() != null && !oi.getItems().isEmpty()) {
            return oi.getItems();
        }
        List<OrderInventoryItem> items = orderInventoryItemRepository.findByOrderInventoryId(oi.getOrderId());
        oi.setItems(items);
        return items;
    }

    private void releaseReservedResources(OrderInventory oi) {
        for (OrderInventoryItem item : loadItems(oi)) {
            int stockUpdated = stockRepository.releaseStock(item.getSkuId(), item.getQuantity());
            if (stockUpdated != 1) {
                throw new AppException(
                        ResponseCode.STOCK_INSUFFICIENT.getCode(),
                        "释放库存失败 skuId=" + item.getSkuId(),
                        ResponseCode.STOCK_INSUFFICIENT.getCategory());
            }
            if (oi.getActivityId() != null) {
                int quotaUpdated = activityQuotaRepository.releaseQuota(
                        oi.getActivityId(), item.getSkuId(), item.getQuantity());
                if (quotaUpdated != 1) {
                    throw new AppException(
                            ResponseCode.QUOTA_INSUFFICIENT.getCode(),
                            "释放活动额度失败 skuId=" + item.getSkuId(),
                            ResponseCode.QUOTA_INSUFFICIENT.getCategory());
                }
            }
        }
    }

    private List<OrderInventoryItem> normalizeItems(Long orderId, List<OrderInventoryItem> raw) {
        Map<Long, Integer> merged = new java.util.HashMap<>();
        for (OrderInventoryItem item : raw) {
            if (item == null || item.getSkuId() == null || item.getQuantity() == null
                    || item.getQuantity() <= 0) {
                throw new AppException(
                        ResponseCode.INVALID_PARAMETER.getCode(),
                        "skuId/数量非法",
                        ResponseCode.INVALID_PARAMETER.getCategory());
            }
            int current = merged.getOrDefault(item.getSkuId(), 0);
            long sum = (long) current + item.getQuantity();
            if (sum > Integer.MAX_VALUE) {
                throw new AppException(
                        ResponseCode.INVALID_PARAMETER.getCode(),
                        "数量溢出",
                        ResponseCode.INVALID_PARAMETER.getCategory());
            }
            merged.put(item.getSkuId(), (int) sum);
        }
        List<OrderInventoryItem> items = new ArrayList<>();
        merged.forEach((skuId, qty) -> {
            items.add(OrderInventoryItem.builder().orderInventoryId(orderId).skuId(skuId).quantity(qty).build());
        });
        items.sort(Comparator.comparing(OrderInventoryItem::getSkuId));
        return items;
    }

    private String inventoryFingerprint(Long spuId, Long activityId, List<OrderInventoryItem> items) {
        String itemsPart = items.stream()
                .map(i -> i.getSkuId() + ":" + i.getQuantity())
                .collect(Collectors.joining(","));
        String canonical = "v1|spuId=" + spuId + "|activityId=" + activityId
                + "|items=" + itemsPart;
        return sha256(canonical);
    }

    private String sha256(String canonical) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(bytes.length * 2);
            for (byte value : bytes) {
                result.append(String.format("%02x", value));
            }
            return result.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }
}
