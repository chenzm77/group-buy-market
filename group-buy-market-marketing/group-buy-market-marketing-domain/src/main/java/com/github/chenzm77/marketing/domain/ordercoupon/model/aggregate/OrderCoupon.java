package com.github.chenzm77.marketing.domain.ordercoupon.model.aggregate;

import com.github.chenzm77.marketing.types.common.Constants;
import com.github.chenzm77.marketing.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;

/**
 * v2.1 TCC：订单级券分支（OrderCoupon）。
 * 状态：RESERVED/ORDER_CONFIRMED/USED/RELEASED/RESTORED/CREATION_CANCELLED。
 * 生命周期（Use/Release/Restore）按 orderId 从本表读取真实券，不信任消息 userCouponId。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderCoupon implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long userCouponId;
    private Long userId;
    private Long spuId;
    private Long discountAmountSnapshot;
    private String resourceFingerprint;
    private String status;
    private String cancelReason;
    private String restoreRefundId;
    private Long version;
    private Long createTime;
    private Long updateTime;

    /** 首次 Try：按 orderId 建立 RESERVED */
    public void reserveAsNew(Long orderId, Long userCouponId, Long userId, Long spuId,
                             Long discountAmount, String fingerprint) {
        long now = now();
        this.orderId = orderId;
        this.userCouponId = userCouponId;
        this.userId = userId;
        this.spuId = spuId;
        this.discountAmountSnapshot = discountAmount;
        this.resourceFingerprint = fingerprint;
        this.status = Constants.OrderCouponStatus.RESERVED;
        this.version = 0L;
        this.createTime = now;
        this.updateTime = now;
    }

    /** 创建 Confirm：RESERVED -> ORDER_CONFIRMED */
    public boolean markCreationConfirmed() {
        if (isOrderConfirmed() || isUsed() || isReleased() || isRestored()) {
            return false; // 幂等或后继 no-op
        }
        if (!isReserved()) {
            throw invalidStatus("只有 RESERVED 可确认创建");
        }
        this.status = Constants.OrderCouponStatus.ORDER_CONFIRMED;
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
        this.status = Constants.OrderCouponStatus.CREATION_CANCELLED;
        this.cancelReason = reason;
        touch();
        return true;
    }

    /** 支付核销：RESERVED/ORDER_CONFIRMED -> USED（生命周期事实证明已 COMMITTED，允许隐式确认） */
    public boolean markUsed() {
        if (isUsed()) {
            return false; // 幂等
        }
        if (!isReserved() && !isOrderConfirmed()) {
            throw invalidStatus("只有 RESERVED/ORDER_CONFIRMED 可核销");
        }
        this.status = Constants.OrderCouponStatus.USED;
        touch();
        return true;
    }

    /** 取消释放：RESERVED/ORDER_CONFIRMED -> RELEASED */
    public boolean release(String reason) {
        if (isReleased()) {
            return false; // 幂等
        }
        if (isUsed() || isRestored()) {
            throw invalidStatus("USED/RESTORED 不能按释放处理");
        }
        if (!isReserved() && !isOrderConfirmed()) {
            throw invalidStatus("只有 RESERVED/ORDER_CONFIRMED 可释放");
        }
        this.status = Constants.OrderCouponStatus.RELEASED;
        this.cancelReason = reason;
        touch();
        return true;
    }

    /** 退款恢复：USED/RESERVED/ORDER_CONFIRMED -> RESTORED（退款是后继事实） */
    public boolean restore(String refundId) {
        if (refundId == null || refundId.trim().isEmpty()) {
            throw new AppException(
                    ResponseCode.INVALID_PARAMETER.getCode(),
                    "refundId不能为空",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }
        if (isRestored()) {
            if (refundId.equals(this.restoreRefundId)) {
                return false; // 幂等
            }
            throw invalidStatus("已恢复，重复退款 refundId 不一致");
        }
        if (!isUsed() && !isReserved() && !isOrderConfirmed()) {
            throw invalidStatus("只有 USED/RESERVED/ORDER_CONFIRMED 可恢复");
        }
        this.status = Constants.OrderCouponStatus.RESTORED;
        this.restoreRefundId = refundId;
        touch();
        return true;
    }

    // ===== 状态查询 =====

    public boolean isReserved() { return Constants.OrderCouponStatus.RESERVED.equals(status); }
    public boolean isOrderConfirmed() { return Constants.OrderCouponStatus.ORDER_CONFIRMED.equals(status); }
    public boolean isUsed() { return Constants.OrderCouponStatus.USED.equals(status); }
    public boolean isReleased() { return Constants.OrderCouponStatus.RELEASED.equals(status); }
    public boolean isRestored() { return Constants.OrderCouponStatus.RESTORED.equals(status); }
    public boolean isCreationCancelled() { return Constants.OrderCouponStatus.CREATION_CANCELLED.equals(status); }

    private AppException invalidStatus(String message) {
        return new AppException(
                ResponseCode.ORDER_COUPON_STATUS_INVALID.getCode(),
                message + "，当前状态=" + this.status,
                ResponseCode.ORDER_COUPON_STATUS_INVALID.getCategory());
    }

    private long now() {
        return Instant.now().getEpochSecond();
    }

    private void touch() {
        this.updateTime = now();
    }
}
