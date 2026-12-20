package com.github.chenzm77.inventory.app.service;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.inventory.domain.activityquota.repository.ActivityQuotaRepository;
import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;
import com.github.chenzm77.inventory.domain.orderinventory.model.entity.OrderInventoryItem;
import com.github.chenzm77.inventory.domain.orderinventory.repository.OrderInventoryItemRepository;
import com.github.chenzm77.inventory.domain.orderinventory.repository.OrderInventoryRepository;
import com.github.chenzm77.inventory.domain.stock.repository.StockRepository;
import com.github.chenzm77.inventory.types.common.Constants;
import com.github.chenzm77.inventory.types.enums.ResponseCode;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 订单预留每次本地事务内的写入顺序。 */
@Service
@RequiredArgsConstructor
public class InventoryReservationTransactions {

    private static final String CANCELLATION_REASON = "ORDER_CREATION_ABORTED";

    private final OrderInventoryRepository orderInventoryRepository;
    private final OrderInventoryItemRepository orderInventoryItemRepository;
    private final StockRepository stockRepository;
    private final ActivityQuotaRepository activityQuotaRepository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void reserveOnce(OrderInventory reservation) {
        saveNewReservation(reservation);
        // 先批量插入明细，缩短热点库存行的持锁时间。后续预占失败时主记录与明细一并回滚。
        orderInventoryItemRepository.saveAll(reservation.getItems());

        Long activityId = reservation.getActivityId();
        // 明细已按 SKU ID 排序。任一库存或额度不足，整单回滚。
        for (OrderInventoryItem item : reservation.getItems()) {
            if (stockRepository.lockStock(item.getSkuId(), item.getQuantity()) != 1) {
                throw new AppException(
                        ResponseCode.STOCK_INSUFFICIENT.getCode(),
                        ResponseCode.STOCK_INSUFFICIENT.getInfo() + " skuId=" + item.getSkuId(),
                        ResponseCode.STOCK_INSUFFICIENT.getCategory());
            }
            if (activityId != null && activityQuotaRepository.lockQuota(activityId, item.getSkuId(), item.getQuantity()) != 1) {
                throw new AppException(
                        ResponseCode.QUOTA_INSUFFICIENT.getCode(),
                        ResponseCode.QUOTA_INSUFFICIENT.getInfo() + " skuId=" + item.getSkuId(),
                        ResponseCode.QUOTA_INSUFFICIENT.getCategory());
            }
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public String existingReservationStatus(OrderInventory requested) {
        OrderInventory existing = requireByOrderId(requested.getOrderId());
        return existing.statusForRepeatedTry(requested.getResourceFingerprint());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void insertCancellationTombstone(Long orderId) {
        saveNewReservation(OrderInventory.createCancelledTombstone(orderId, CANCELLATION_REASON));
    }

    /** 创建 Confirm：RESERVED -> ORDER_CONFIRMED（只改参与状态，不改库存计数） */
    @Transactional
    public void confirmOrderCreation(Long orderId) {
        OrderInventory reservation = orderInventoryRepository.findByOrderIdForUpdate(orderId);
        if (reservation == null) {
            throw new AppException(
                    ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                    "无订单库存参与记录，创建决策协议错误 orderId=" + orderId,
                    ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCategory());
        }
        if (!reservation.markCreationConfirmed()) {
            return; // 幂等或后继 no-op
        }
        int updated = orderInventoryRepository.updateStatus(reservation, Constants.OrderInventoryStatus.RESERVED);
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

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void cancelExistingReservation(Long orderId) {
        OrderInventory reservation = requireByOrderId(orderId);
        if (!reservation.markCreationCancelled(CANCELLATION_REASON)) {
            return;
        }
        releaseReservedResources(reservation);
        int updated = orderInventoryRepository.updateStatus(reservation, Constants.OrderInventoryStatus.RESERVED);
        if (updated != 1) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "创建 Cancel CAS 失败 orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
    }

    /** MarkOrderInventorySold：RESERVED/ORDER_CONFIRMED -> SOLD（locked -> sold） */
    @Transactional
    public void markOrderInventorySold(Long orderId) {
        OrderInventory reservation = requireByOrderId(orderId);
        String fromStatus = reservation.getStatus();
        if (!reservation.markOrderSold()) {
            return; // 幂等
        }
        for (OrderInventoryItem item : loadItems(reservation)) {
            int updated = stockRepository.confirmStock(item.getSkuId(), item.getQuantity());
            if (updated != 1) {
                throw new AppException(
                        ResponseCode.STOCK_INSUFFICIENT.getCode(),
                        "卖出库存失败 skuId=" + item.getSkuId(),
                        ResponseCode.STOCK_INSUFFICIENT.getCategory());
            }
            if (reservation.getActivityId() != null) {
                int quotaUpdated = activityQuotaRepository.confirmQuota(
                        reservation.getActivityId(), item.getSkuId(), item.getQuantity());
                if (quotaUpdated != 1) {
                    throw new AppException(
                            ResponseCode.QUOTA_INSUFFICIENT.getCode(),
                            "确认活动额度失败 skuId=" + item.getSkuId(),
                            ResponseCode.QUOTA_INSUFFICIENT.getCategory());
                }
            }
        }
        int updated = orderInventoryRepository.updateStatus(reservation, fromStatus);
        if (updated != 1) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "卖出库存 CAS 失败 orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
    }

    /** ReleaseOrderInventory：RESERVED/ORDER_CONFIRMED -> RELEASED（locked -> available） */
    @Transactional
    public void releaseOrderInventory(Long orderId, String reason) {
        OrderInventory reservation = orderInventoryRepository.findByOrderIdForUpdate(orderId);
        if (reservation == null) {
            return; // 找不到记录，幂等忽略
        }
        String fromStatus = reservation.getStatus();
        if (!reservation.release(reason)) {
            return;
        }
        releaseReservedResources(reservation);
        int updated = orderInventoryRepository.updateStatus(reservation, fromStatus);
        if (updated != 1) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "释放库存 CAS 失败 orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
    }

    /** ReverseOrderInventory：SOLD/RESERVED/ORDER_CONFIRMED -> REFUNDED（sold/locked -> available） */
    @Transactional
    public void reverseOrderInventory(String refundNo, Long orderId, boolean restock) {
        OrderInventory reservation = requireByOrderId(orderId);
        boolean sold = reservation.isSold();
        String fromStatus = reservation.getStatus();
        if (!reservation.refund(refundNo)) {
            return;
        }
        for (OrderInventoryItem item : loadItems(reservation)) {
            int updated;
            if (!restock) {
                updated = stockRepository.markReturnedStockUnavailable(item.getSkuId(), item.getQuantity(), sold);
            } else if (sold) {
                updated = stockRepository.refundStock(item.getSkuId(), item.getQuantity());
            } else {
                updated = stockRepository.releaseStock(item.getSkuId(), item.getQuantity());
            }
            if (updated != 1) {
                throw new AppException(
                        ResponseCode.STOCK_INSUFFICIENT.getCode(),
                        "退回库存失败 skuId=" + item.getSkuId(),
                        ResponseCode.STOCK_INSUFFICIENT.getCategory());
            }
            if (reservation.getActivityId() != null) {
                if (sold) {
                    int quotaUpdated = activityQuotaRepository.refundQuota(
                            reservation.getActivityId(), item.getSkuId(), item.getQuantity());
                    if (quotaUpdated != 1) {
                        throw new AppException(
                                ResponseCode.QUOTA_INSUFFICIENT.getCode(),
                                "退款活动额度失败 skuId=" + item.getSkuId(),
                                ResponseCode.QUOTA_INSUFFICIENT.getCategory());
                    }
                } else {
                    int quotaUpdated = activityQuotaRepository.releaseQuota(
                            reservation.getActivityId(), item.getSkuId(), item.getQuantity());
                    if (quotaUpdated != 1) {
                        throw new AppException(
                                ResponseCode.QUOTA_INSUFFICIENT.getCode(),
                                "释放活动额度失败 skuId=" + item.getSkuId(),
                                ResponseCode.QUOTA_INSUFFICIENT.getCategory());
                    }
                }
            }
        }
        int updated = orderInventoryRepository.updateStatus(reservation, fromStatus);
        if (updated != 1) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "退款库存 CAS 失败 orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
    }

    private void saveNewReservation(OrderInventory reservation) {
        try {
            orderInventoryRepository.save(reservation);
        } catch (DuplicateKeyException duplicateOrderId) {
            // 只有主表撞主键才让调用方在事务回滚后读取已有预留。
            throw new ReservationAlreadyExistsException(duplicateOrderId);
        }
    }

    private OrderInventory requireByOrderId(Long orderId) {
        OrderInventory reservation = orderInventoryRepository.findByOrderIdForUpdate(orderId);
        if (reservation == null) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_NOT_FOUND.getCode(),
                    "orderId=" + orderId + " 对应的订单库存记录不存在",
                    ResponseCode.ORDER_INVENTORY_NOT_FOUND.getCategory());
        }
        return reservation;
    }

    private List<OrderInventoryItem> loadItems(OrderInventory reservation) {
        if (reservation.getItems() != null && !reservation.getItems().isEmpty()) {
            return reservation.getItems();
        }
        List<OrderInventoryItem> items = orderInventoryItemRepository.findByOrderInventoryId(reservation.getOrderId());
        reservation.setItems(items);
        return items;
    }

    private void releaseReservedResources(OrderInventory reservation) {
        for (OrderInventoryItem item : loadItems(reservation)) {
            int stockUpdated = stockRepository.releaseStock(item.getSkuId(), item.getQuantity());
            if (stockUpdated != 1) {
                throw new AppException(
                        ResponseCode.STOCK_INSUFFICIENT.getCode(),
                        "释放库存失败 skuId=" + item.getSkuId(),
                        ResponseCode.STOCK_INSUFFICIENT.getCategory());
            }
            if (reservation.getActivityId() != null) {
                int quotaUpdated = activityQuotaRepository.releaseQuota(
                        reservation.getActivityId(), item.getSkuId(), item.getQuantity());
                if (quotaUpdated != 1) {
                    throw new AppException(
                            ResponseCode.QUOTA_INSUFFICIENT.getCode(),
                            "释放活动额度失败 skuId=" + item.getSkuId(),
                            ResponseCode.QUOTA_INSUFFICIENT.getCategory());
                }
            }
        }
    }

    static final class ReservationAlreadyExistsException extends RuntimeException {

        ReservationAlreadyExistsException(DuplicateKeyException cause) {
            super(cause);
        }
    }
}
