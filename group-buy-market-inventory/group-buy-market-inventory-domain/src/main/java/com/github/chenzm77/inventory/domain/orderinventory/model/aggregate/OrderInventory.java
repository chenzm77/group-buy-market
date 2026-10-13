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
import java.time.Instant;
import java.util.List;

/**
 * v2.0：订单库存状态聚合根（充血模型）。
 * 替代 InventoryDeduction + StockLog 主流程职责。
 * 方法名表达业务动作，内部封装幂等/状态校验/状态流转。
 *
 * @return true 表示本次发生真实状态变化，DomainService 需继续执行库存操作和持久化
 * @return false 幂等命中，DomainService 可直接返回/跳过
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderInventory implements Serializable {
    private static final long serialVersionUID = 1L;

    private String requestId;
    private Long orderId;
    private Long spuId;
    private Long skuId;
    private Long activityId;
    private Integer quantity;
    private String resourceFingerprint;
    private String status;
    private String cancelReason;
    private String refundId;
    private Long version;
    private Long createTime;
    private Long updateTime;
    /** 多 SKU 明细（一单一 SPU、多 SKU；新链路必填） */
    private List<OrderInventoryItem> items;

    // ===== TCC 创建链路状态机（RESERVED/ORDER_CONFIRMED/SOLD/RELEASED/REFUNDED/CREATION_CANCELLED） =====

    /** 首次 Try：按 orderId 建立 RESERVED（含 fingerprint/明细） */
    public void reserveAsNew(Long orderId, Long spuId, Long activityId, String fingerprint) {
        long now = now();
        this.orderId = orderId;
        this.spuId = spuId;
        this.activityId = activityId;
        this.resourceFingerprint = fingerprint;
        this.status = Constants.OrderInventoryStatus.RESERVED;
        this.version = 0L;
        this.createTime = now;
        this.updateTime = now;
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
        if (!isReserved()) {
            throw invalidStatus("只有 RESERVED 可取消创建");
        }
        this.status = Constants.OrderInventoryStatus.CREATION_CANCELLED;
        this.cancelReason = reason;
        touch();
        return true;
    }

    /** 支付后卖出：RESERVED/ORDER_CONFIRMED -> SOLD（生命周期事实证明已 COMMITTED，允许隐式确认） */
    public boolean markOrderSold() {
        if (isSold()) {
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
        if (isSold() || isRefunded()) {
            throw invalidStatus("SOLD/REFUNDED 不能释放，应走退款");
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
        if (refundId == null || refundId.trim().isEmpty()) {
            throw new AppException(
                    ResponseCode.INVALID_PARAMETER.getCode(),
                    "refundId不能为空",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }
        if (isRefunded()) {
            if (refundId.equals(this.refundId)) {
                return false; // 幂等
            }
            throw invalidStatus("已退款，重复退款 refundId 不一致");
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
