package com.github.chenzm77.inventory.domain.orderinventory.model.aggregate;

import com.github.chenzm77.inventory.domain.orderinventory.model.entity.OrderInventoryItem;
import com.github.chenzm77.inventory.types.common.Constants;
import com.github.chenzm77.inventory.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 一笔订单的库存预留，负责记录预留明细及预留的状态流转。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderInventory implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long spuId;
    private Long activityId;
    private String resourceFingerprint;
    private String status;
    private String cancelReason;
    private String refundId;
    private Long version;
    private Long createTime;
    private Long updateTime;
    /** 一笔订单预留的各个 SKU 及其数量。 */
    private List<OrderInventoryItem> items;

    // ===== TCC 创建链路状态机（RESERVED/ORDER_CONFIRMED/SOLD/RELEASED/REFUNDED/CREATION_CANCELLED） =====

    /** 整理预留明细并建立待保存的预留。 */
    public static OrderInventory reserveAsNew(Long orderId, Long spuId, Long activityId,
                                              List<OrderInventoryItem> requestedItems) {
        if (orderId == null || requestedItems == null || requestedItems.isEmpty()) {
            throw new AppException(
                    ResponseCode.INVALID_PARAMETER.getCode(),
                    "orderId 与 items 必填",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }
        List<OrderInventoryItem> items = normalizeItems(orderId, requestedItems);
        long now = Instant.now().getEpochSecond();
        return OrderInventory.builder()
                .orderId(orderId)
                .spuId(spuId)
                .activityId(activityId)
                .resourceFingerprint(inventoryFingerprint(spuId, activityId, items))
                .status(Constants.OrderInventoryStatus.RESERVED)
                .version(0L)
                .createTime(now)
                .updateTime(now)
                .items(items)
                .build();
    }

    public String statusForRepeatedTry(String fingerprint) {
        if (isCreationCancelled()) {
            throw new AppException(
                    ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                    "订单创建已取消（墓碑），拒绝迟到 Try orderId=" + orderId,
                    ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCategory());
        }
        if (!Objects.equals(resourceFingerprint, fingerprint)) {
            throw new AppException(
                    ResponseCode.INVENTORY_RESERVATION_CONFLICT.getCode(),
                    "同一 orderId 不同 fingerprint orderId=" + orderId,
                    ResponseCode.INVENTORY_RESERVATION_CONFLICT.getCategory());
        }
        if (!isReserved() && !isOrderConfirmed() && !isSold()) {
            throw new AppException(
                    ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                    "库存资源已进入不可重试状态 " + status + " orderId=" + orderId,
                    ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCategory());
        }
        return status;
    }

    /** Cancel 先于 Try 到达时建立空回滚墓碑，阻止迟到 Try（悬挂）。 */
    public static OrderInventory createCancelledTombstone(Long orderId, String reason) {
        long now = Instant.now().getEpochSecond();
        return OrderInventory.builder()
                .orderId(orderId)
                .status(Constants.OrderInventoryStatus.CREATION_CANCELLED)
                .cancelReason(reason)
                .version(0L)
                .createTime(now)
                .updateTime(now)
                .build();
    }

    /** 创建 Confirm：RESERVED -> ORDER_CONFIRMED（只改参与状态，不改库存计数） */
    public boolean markCreationConfirmed() {
        if (isOrderConfirmed() || isSold() || isReleased() || isRefunded()) {
            return false; // 幂等或后继 no-op
        }
        if (!isReserved()) {
            throw invalidStatus("只有 RESERVED 可确认创建");
        }
        this.status = Constants.OrderInventoryStatus.ORDER_CONFIRMED;
        touch();
        return true;
    }

    /** 创建 Cancel：RESERVED -> CREATION_CANCELLED */
    public boolean markCreationCancelled(String reason) {
        if (isCreationCancelled()) {
            return false; // 幂等
        }
        if (isOrderConfirmed() || isSold() || isReleased() || isRefunded()) {
            throw new AppException(
                    ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                    "订单已确认/售出/释放/退款，不能按创建失败释放 orderId=" + orderId,
                    ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCategory());
        }
        if (!isReserved()) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "只有 RESERVED 可创建 Cancel orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
        this.status = Constants.OrderInventoryStatus.CREATION_CANCELLED;
        this.cancelReason = reason;
        touch();
        return true;
    }

    /** 支付后卖出：RESERVED/ORDER_CONFIRMED -> SOLD（生命周期事实证明已 COMMITTED，允许隐式确认） */
    public boolean markOrderSold() {
        if (isSold() || isRefunded()) {
            return false; // 幂等
        }
        if (!isReserved() && !isOrderConfirmed()) {
            throw invalidStatus("只有 RESERVED/ORDER_CONFIRMED 可卖出");
        }
        this.status = Constants.OrderInventoryStatus.SOLD;
        touch();
        return true;
    }

    /** 取消释放：RESERVED/ORDER_CONFIRMED -> RELEASED */
    public boolean release(String reason) {
        if (isReleased()) {
            return false; // 幂等
        }
        if (isSold() || isRefunded() || isCreationCancelled()) {
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "SOLD/REFUNDED/CREATION_CANCELLED 不能按释放处理 orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
        if (!isReserved() && !isOrderConfirmed()) {
            throw invalidStatus("只有 RESERVED/ORDER_CONFIRMED 可释放");
        }
        this.status = Constants.OrderInventoryStatus.RELEASED;
        this.cancelReason = reason;
        touch();
        return true;
    }

    /** 退款：SOLD -> REFUNDED（sold->available）；RESERVED/ORDER_CONFIRMED -> REFUNDED（locked->available，拼团未成团） */
    public boolean refund(String refundId) {
        if (isRefunded()) {
            if (Objects.equals(this.refundId, refundId)) {
                return false; // 幂等
            }
            throw new AppException(
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                    "已退款，重复退款 refundId 不一致 orderId=" + orderId,
                    ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
        }
        if (refundId == null || refundId.trim().isEmpty()) {
            throw new AppException(
                    ResponseCode.INVALID_PARAMETER.getCode(),
                    "refundId不能为空",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }
        if (!isSold() && !isReserved() && !isOrderConfirmed()) {
            throw invalidStatus("只有 SOLD/RESERVED/ORDER_CONFIRMED 可退款");
        }
        this.status = Constants.OrderInventoryStatus.REFUNDED;
        this.refundId = refundId;
        touch();
        return true;
    }

    // ===== 新状态查询 =====

    public boolean isReserved() {
        return Constants.OrderInventoryStatus.RESERVED.equals(this.status);
    }

    public boolean isOrderConfirmed() {
        return Constants.OrderInventoryStatus.ORDER_CONFIRMED.equals(this.status);
    }

    public boolean isSold() {
        return Constants.OrderInventoryStatus.SOLD.equals(this.status);
    }

    public boolean isCreationCancelled() {
        return Constants.OrderInventoryStatus.CREATION_CANCELLED.equals(this.status);
    }

    public boolean isReleased() {
        return Constants.OrderInventoryStatus.RELEASED.equals(this.status);
    }

    public boolean isRefunded() {
        return Constants.OrderInventoryStatus.REFUNDED.equals(this.status);
    }

    // ===== 内部工具 =====

    private static List<OrderInventoryItem> normalizeItems(Long orderId, List<OrderInventoryItem> raw) {
        Map<Long, Integer> merged = new HashMap<>();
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

    private static String inventoryFingerprint(Long spuId, Long activityId, List<OrderInventoryItem> items) {
        String itemsPart = items.stream()
                .map(i -> i.getSkuId() + ":" + i.getQuantity())
                .collect(Collectors.joining(","));
        String canonical = "v1|spuId=" + spuId + "|activityId=" + activityId
                + "|items=" + itemsPart;
        return sha256(canonical);
    }

    private static String sha256(String canonical) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    private AppException invalidStatus(String message) {
        return new AppException(
                ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                message + "，当前状态=" + this.status,
                ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCategory());
    }

    private long now() {
        return Instant.now().getEpochSecond();
    }

    private void touch() {
        this.updateTime = now();
    }
}
