package com.github.chenzm77.refund.domain.refund.model.aggregate;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.refund.domain.refund.model.valueobject.RefundType;
import com.github.chenzm77.refund.types.enums.ResponseCode;
import lombok.*;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import static com.github.chenzm77.refund.domain.refund.model.valueobject.RefundType.*;
import static com.github.chenzm77.refund.types.common.Constants.RefundStatus.*;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RefundOrder {
    private Long id;
    private String refundNo;
    private Long orderId;
    private Long userId;
    private Long refundAmount;
    private RefundType refundType;
    private String reason;
    private String status;
    private Long approveUserId;
    private Long approveTime;
    private String rejectReason;
    private String failReason;
    private String returnLogisticsCompany;
    private String returnLogisticsNo;
    private Long returnShipTime;
    private Long inspectionTime;
    private Long inspectionUserId;
    private Boolean restock;
    private Long refundTime;
    private Long createTime;
    private Long updateTime;
    private long version;

    public static RefundOrder create(Long orderId, Long userId, Long amount, String reason, RefundType type) {
        if (orderId == null || userId == null || amount == null || amount <= 0
                || (reason != null && reason.length() > 1024)) throw failure(ResponseCode.INVALID_PARAMETER);
        var refund = RefundOrder.builder().orderId(orderId).userId(userId).refundAmount(amount)
                .refundNo(UUID.randomUUID().toString().replace("-", "")).refundType(type).reason(reason)
                .createTime(now()).build();
        if (type == SYSTEM_REFUND) {
            refund.restock = true;
            refund.transition(REFUNDING);
        } else {
            refund.transition(type == BEFORE_SHIPMENT_REFUND ? WAIT_CANCEL_FULFILLMENT : APPLIED);
        }
        return refund;
    }

    public boolean requestReturn(String reason) {
        if (!CANCEL_REJECTED.equals(status)) return false;
        if (reason != null && reason.length() > 1024) throw failure(ResponseCode.INVALID_PARAMETER);
        this.refundType = RETURN_AND_REFUND;
        this.reason = reason;
        this.rejectReason = null;
        transition(APPLIED);
        return true;
    }

    public void approve(Long operatorId, Long expectedVersion) {
        requireVersion(expectedVersion);
        mustBe(APPLIED);
        approveUserId = operatorId;
        approveTime = now();
        transition(APPROVED);
    }

    public void reject(Long operatorId, String reason, Long expectedVersion) {
        requireVersion(expectedVersion);
        mustBe(APPLIED);
        if (reason == null || reason.isBlank() || reason.length() > 1024) throw failure(ResponseCode.INVALID_PARAMETER);
        approveUserId = operatorId;
        approveTime = now();
        rejectReason = reason;
        transition(REJECTED);
    }

    public void shipGoods(String company, String trackingNumber, Long expectedVersion) {
        requireVersion(expectedVersion);
        mustBe(APPROVED);
        if (company == null || company.isBlank() || company.length() > 128
                || trackingNumber == null || trackingNumber.isBlank() || trackingNumber.length() > 128) {
            throw failure(ResponseCode.INVALID_PARAMETER);
        }
        returnLogisticsCompany = company.strip();
        returnLogisticsNo = trackingNumber.strip();
        returnShipTime = now();
        transition(RETURN_SHIPPED);
    }

    public void confirmReturnReceived(Long operatorId, Boolean restock, Long expectedVersion) {
        requireVersion(expectedVersion);
        mustBe(RETURN_SHIPPED);
        if (operatorId == null || restock == null) throw failure(ResponseCode.INVALID_PARAMETER);
        inspectionUserId = operatorId;
        inspectionTime = now();
        this.restock = restock;
        transition(REFUNDING);
    }

    public boolean recordCancellation(long refundVersion, boolean canceled) {
        if (!WAIT_CANCEL_FULFILLMENT.equals(status) || version != refundVersion) return false;
        if (canceled) {
            restock = true;
            transition(REFUNDING);
        } else {
            rejectReason = "商品已发出，送达后可申请退货退款";
            transition(CANCEL_REJECTED);
        }
        return true;
    }

    public boolean complete(Long paymentOrderId, Long amount, Long refundedAt) {
        assertPayment(paymentOrderId, amount);
        if (SUCCESS.equals(status)) return false;
        // 同一渠道退款流水的到账结果为最终事实，可能先于人工重试命令消费。
        if (!REFUNDING.equals(status) && !FAILED.equals(status)) throw failure(ResponseCode.REFUND_STATUS_INVALID);
        if (refundedAt == null || refundedAt <= 0) throw failure(ResponseCode.INVALID_PARAMETER);
        refundTime = refundedAt / 1000;
        failReason = null;
        transition(SUCCESS);
        return true;
    }

    public boolean fail(Long paymentOrderId, Long amount, long refundVersion, String reason) {
        assertPayment(paymentOrderId, amount);
        if (!REFUNDING.equals(status) || version != refundVersion) return false;
        failReason = reason;
        transition(FAILED);
        return true;
    }

    public void retry(Long expectedVersion) {
        requireVersion(expectedVersion);
        mustBe(FAILED);
        failReason = null;
        transition(REFUNDING);
    }

    public void assertOwner(Long currentUserId) {
        if (currentUserId == null || !currentUserId.equals(userId)) throw failure(ResponseCode.REFUND_ACCESS_DENIED);
    }

    public void assertPayment(Long paymentOrderId, Long amount) {
        if (!Objects.equals(orderId, paymentOrderId) || !Objects.equals(refundAmount, amount)) {
            throw failure(ResponseCode.REFUND_STATUS_INVALID);
        }
    }

    private void requireVersion(Long expectedVersion) {
        if (expectedVersion == null || expectedVersion != version) throw failure(ResponseCode.REFUND_STATUS_INVALID);
    }

    private void mustBe(String expected) {
        if (!expected.equals(status)) throw failure(ResponseCode.REFUND_STATUS_INVALID);
    }

    private void transition(String nextStatus) {
        status = nextStatus;
        updateTime = now();
        version++;
    }

    private static long now() {
        return Instant.now().getEpochSecond();
    }

    private static AppException failure(ResponseCode code) {
        return new AppException(code.getCode(), code.getInfo(), code.getCategory());
    }
}
