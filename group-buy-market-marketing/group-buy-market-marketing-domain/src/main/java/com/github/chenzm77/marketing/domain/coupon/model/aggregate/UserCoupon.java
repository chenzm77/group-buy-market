package com.github.chenzm77.marketing.domain.coupon.model.aggregate;

import com.github.chenzm77.marketing.types.common.Constants;
import com.github.chenzm77.marketing.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

/**
 * v2.1：用户券（券资源实体，本身就是有生命周期的状态机）。
 * 状态：AVAILABLE → RESERVING → LOCKED → USED；旁支 EXPIRED；USED → AVAILABLE/补发。
 * 方法返回 boolean：true=真实变化，false=幂等命中。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserCoupon implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long userCouponId;
    private Long templateId;
    private Long userId;
    private Long spuId;
    private Long discountAmountSnapshot;
    private String status;
    private Long receivedAt;
    private Long validFrom;
    private Long validUntil;
    private String reservationRequestId;
    private Long reservationOrderId;
    private Long reservationExpireTime;
    private Long lockOrderId;
    private Long usedOrderId;
    private String restoreRefundId;
    private Long version;
    private Long createTime;
    private Long updateTime;

    /** 订单创建前按 requestId 预留：AVAILABLE → RESERVING */
    public boolean reserve(String requestId, long expireAtMs) {
        if (isExpired()) {
            return false;
        }
        if (!isAvailable()) {
            return false;
        }
        if (!isEffective()) {
            this.status = Constants.CouponStatus.EXPIRED;
            touch();
            return false;
        }
        this.status = Constants.CouponStatus.RESERVING;
        this.reservationRequestId = requestId;
        this.reservationExpireTime = expireAtMs;
        touch();
        return true;
    }

    /** TCC Try：按 orderId 预留 AVAILABLE → RESERVING（reservationOrderId 绑定） */
    public boolean reserveByOrderId(Long orderId, long expireAtMs) {
        if (isExpired()) return false;
        if (!isAvailable()) return false;
        if (!isEffective()) { this.status = Constants.CouponStatus.EXPIRED; touch(); return false; }
        this.status = Constants.CouponStatus.RESERVING;
        this.reservationOrderId = orderId;
        this.reservationExpireTime = expireAtMs;
        touch();
        return true;
    }

    /** 订单落库后绑定 orderId：RESERVING → LOCKED；相同 orderId 幂等，不同拒绝 */
    public boolean bindOrder(Long orderId) {
        if (isLocked() && orderId.equals(this.lockOrderId)) {
            return false; // 幂等
        }
        if (!isReserving()) {
            throw new AppException(
                    ResponseCode.COUPON_STATUS_INVALID.getCode(),
                    ResponseCode.COUPON_STATUS_INVALID.getInfo(),
                    ResponseCode.COUPON_STATUS_INVALID.getCategory());
        }
        if (this.lockOrderId != null && !this.lockOrderId.equals(orderId)) {
            throw new AppException(
                    ResponseCode.COUPON_BIND_DIFFERENT_ORDER.getCode(),
                    ResponseCode.COUPON_BIND_DIFFERENT_ORDER.getInfo(),
                    ResponseCode.COUPON_BIND_DIFFERENT_ORDER.getCategory());
        }
        this.status = Constants.CouponStatus.LOCKED;
        this.lockOrderId = orderId;
        touch();
        return true;
    }

    /** 支付成功核销：LOCKED → USED */
    public boolean use(Long orderId) {
        if (isUsed()) {
            return false; // 幂等
        }
        if (!isLocked()) {
            throw new AppException(
                    ResponseCode.COUPON_STATUS_INVALID.getCode(),
                    ResponseCode.COUPON_STATUS_INVALID.getInfo(),
                    ResponseCode.COUPON_STATUS_INVALID.getCategory());
        }
        this.status = Constants.CouponStatus.USED;
        this.usedOrderId = orderId;
        touch();
        return true;
    }

    /** 取消/释放：LOCKED → AVAILABLE（未过期）或 EXPIRED */
    public boolean release(String reason) {
        if (isAvailable() || isExpired()) {
            return false; // 幂等
        }
        if (!isLocked() && !isReserving()) {
            return false;
        }
        if (isEffective()) {
            this.status = Constants.CouponStatus.AVAILABLE;
        } else {
            this.status = Constants.CouponStatus.EXPIRED;
        }
        this.reservationRequestId = null;
        this.reservationExpireTime = null;
        this.lockOrderId = null;
        touch();
        return true;
    }

    /** 预留超时释放：RESERVING → AVAILABLE/EXPIRED */
    public boolean releaseReservation() {
        if (!isReserving()) {
            return false;
        }
        return release("RESERVATION_TIMEOUT");
    }

    /** 退款恢复：USED → AVAILABLE（未过期）；已过期由业务层补发新券 */
    public boolean restoreByRefund(String refundId) {
        if (isAvailable()) {
            return false; // 幂等
        }
        if (!isUsed()) {
            return false;
        }
        if (isEffective()) {
            this.status = Constants.CouponStatus.AVAILABLE;
        }
        // 过期则保持 USED，由业务层补发
        this.restoreRefundId = refundId;
        touch();
        return true;
    }

    /** 过期：AVAILABLE/RESERVING → EXPIRED */
    public boolean expire() {
        if (isExpired()) {
            return false;
        }
        if (!isAvailable() && !isReserving()) {
            return false;
        }
        this.status = Constants.CouponStatus.EXPIRED;
        touch();
        return true;
    }

    public long previewDiscount(Long requestUserId, Long requestSpuId, Long baseAmount) {
        if (!Objects.equals(requestUserId, userId)) {
            throw new AppException(
                    ResponseCode.COUPON_STATUS_INVALID.getCode(),
                    ResponseCode.COUPON_STATUS_INVALID.getInfo(),
                    ResponseCode.COUPON_STATUS_INVALID.getCategory());
        }
        if (!Objects.equals(requestSpuId, spuId)) {
            throw new AppException(
                    ResponseCode.COUPON_NOT_MATCH_SPU.getCode(),
                    ResponseCode.COUPON_NOT_MATCH_SPU.getInfo(),
                    ResponseCode.COUPON_NOT_MATCH_SPU.getCategory());
        }
        if (!isEffective()) {
            throw new AppException(
                    ResponseCode.COUPON_EXPIRED.getCode(),
                    ResponseCode.COUPON_EXPIRED.getInfo(),
                    ResponseCode.COUPON_EXPIRED.getCategory());
        }
        // 券已被其他订单预留/锁定：明确不可用，禁止静默按原价下单
        if (!isAvailable()) {
            throw new AppException(
                    ResponseCode.COUPON_STATUS_INVALID.getCode(),
                    ResponseCode.COUPON_STATUS_INVALID.getInfo(),
                    ResponseCode.COUPON_STATUS_INVALID.getCategory());
        }
        long discount = getDiscountAmountSnapshot() == null ? 0L : getDiscountAmountSnapshot();
        if (baseAmount == null || discount <= 0 || discount >= baseAmount) {
            throw new AppException(
                    ResponseCode.COUPON_STATUS_INVALID.getCode(),
                    "用券后实付金额必须大于零",
                    ResponseCode.COUPON_STATUS_INVALID.getCategory());
        }
        return discount;
    }

    public void assertReservable(Long requestUserId, Long requestSpuId, Long baseAmount, Long expectedDiscount) {
        if (!Objects.equals(userId, requestUserId) || !Objects.equals(spuId, requestSpuId)) {
            throw new AppException(ResponseCode.COUPON_NOT_FOUND.getCode(), "券不存在/不匹配",
                    ResponseCode.COUPON_NOT_FOUND.getCategory());
        }
        if (!isAvailable()) {
            throw new AppException(ResponseCode.COUPON_STATUS_INVALID.getCode(), "券不可用",
                    ResponseCode.COUPON_STATUS_INVALID.getCategory());
        }
        if (!isEffective()) {
            throw new AppException(ResponseCode.COUPON_EXPIRED.getCode(), "券已过期",
                    ResponseCode.COUPON_EXPIRED.getCategory());
        }
        if (!Objects.equals(expectedDiscount, discountAmountSnapshot) || expectedDiscount == null
                || expectedDiscount <= 0 || baseAmount == null || expectedDiscount >= baseAmount) {
            throw new AppException(ResponseCode.COUPON_STATUS_INVALID.getCode(), "券优惠与冻结报价不符",
                    ResponseCode.COUPON_STATUS_INVALID.getCategory());
        }
    }

    public boolean isEffective() {
        long now = System.currentTimeMillis();
        return validFrom != null && validUntil != null
                && validFrom <= now && now < validUntil;
    }

    public boolean isAvailable() { return Constants.CouponStatus.AVAILABLE.equals(status); }
    public boolean isReserving() { return Constants.CouponStatus.RESERVING.equals(status); }
    public boolean isLocked() { return Constants.CouponStatus.LOCKED.equals(status); }
    public boolean isUsed() { return Constants.CouponStatus.USED.equals(status); }
    public boolean isExpired() { return Constants.CouponStatus.EXPIRED.equals(status); }

    private void touch() {
        this.updateTime = Instant.now().getEpochSecond();
    }
}
