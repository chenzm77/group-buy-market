package com.github.chenzm77.payment.domain.payment.model.aggregate;

import com.github.chenzm77.payment.types.common.Constants;
import com.github.chenzm77.payment.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentOrder implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    private Long orderId;
    private String paymentNo;
    private String payForm;
    private String payUrl;
    private String channel;
    private Long amount;
    private String subject;
    private String status;
    private String channelOrderNo;
    private String channelResponse;
    private Long callbackTime;
    private Long paymentDeadlineAt;
    private Long paidAt;
    private Long nextQueryAt;
    private int queryCount;
    private String refundNo;
    private String refundSource;
    private long refundVersion;
    private String refundReason;
    private Long refundedAt;
    private Long nextRefundRetryAt;
    private int refundRetryCount;
    private String refundReviewReason;
    private Long createTime;
    private Long updateTime;

    public static PaymentOrder init(Long orderId, String paymentNo, String channel, Long amount, String subject) {
        long now = Instant.now().getEpochSecond();
        return PaymentOrder.builder()
                .orderId(orderId)
                .paymentNo(paymentNo)
                .channel(channel)
                .amount(amount)
                .subject(subject)
                .status(Constants.PaymentStatus.INIT)
                .createTime(now)
                .updateTime(now)
                .build();
    }

    public void paying(String payForm, String payUrl) {
        mustBe(Constants.PaymentStatus.INIT);
        this.payForm = payForm;
        this.payUrl = payUrl;
        this.status = Constants.PaymentStatus.PAYING;
        touch();
    }

    public void success(String channelOrderNo, String channelResponse, long paidAt, boolean callback) {
        if (!awaitsTradeResult() && !Constants.PaymentStatus.CLOSED.equals(this.status)) {
            throw new AppException(
                    ResponseCode.PAYMENT_STATUS_INVALID.getCode(),
                    "当前状态不可支付成功",
                    ResponseCode.PAYMENT_STATUS_INVALID.getCategory());
        }
        this.channelOrderNo = channelOrderNo;
        this.channelResponse = channelResponse;
        this.paidAt = paidAt;
        if (callback) this.callbackTime = Instant.now().getEpochSecond();
        this.status = Constants.PaymentStatus.SUCCESS;
        touch();
    }

    public boolean awaitsTradeResult() {
        return isPaying() || Constants.PaymentStatus.CLOSING.equals(status);
    }

    public void requestClose() {
        mustBe(Constants.PaymentStatus.PAYING);
        status = Constants.PaymentStatus.CLOSING;
        nextQueryAt = System.currentTimeMillis();
        touch();
    }

    public void close() {
        if (!Constants.PaymentStatus.INIT.equals(this.status) && !awaitsTradeResult()) {
            throw new AppException(
                    ResponseCode.PAYMENT_STATUS_INVALID.getCode(),
                    "当前状态不可关闭",
                    ResponseCode.PAYMENT_STATUS_INVALID.getCategory());
        }
        this.status = Constants.PaymentStatus.CLOSED;
        touch();
    }

    public void refunding(String refundNo, String refundSource, long refundVersion, String refundReason, long nextAttemptAt) {
        if (!Constants.PaymentStatus.REFUND_FAILED.equals(this.status)) mustBe(Constants.PaymentStatus.SUCCESS);
        this.refundVersion = refundVersion;
        this.refundRetryCount = 0;
        this.refundReviewReason = null;
        this.refundNo = refundNo;
        this.refundSource = refundSource;
        this.refundReason = refundReason;
        this.nextRefundRetryAt = nextAttemptAt;
        this.status = Constants.PaymentStatus.REFUNDING;
        touch();
    }

    public void refunded(String channelResponse, long refundedAt) {
        if (!Constants.PaymentStatus.REFUNDING.equals(this.status) && !Constants.PaymentStatus.REFUND_REVIEW.equals(this.status) && !Constants.PaymentStatus.REFUNDED.equals(this.status)) {
            throw new AppException(
                    ResponseCode.PAYMENT_STATUS_INVALID.getCode(),
                    "当前状态不可退款成功",
                    ResponseCode.PAYMENT_STATUS_INVALID.getCategory());
        }
        this.channelResponse = channelResponse;
        this.refundedAt = refundedAt;
        this.refundReviewReason = null;
        this.nextRefundRetryAt = null;
        this.status = Constants.PaymentStatus.REFUNDED;
        touch();
    }

    public boolean hasRefundAmountMismatch() {
        return "AMOUNT_MISMATCH".equals(refundReviewReason);
    }

    public void requireRefundReview(boolean amountMismatch) {
        mustBe(Constants.PaymentStatus.REFUNDING);
        // 一旦出现渠道金额冲突，后续复核只能查询原流水，不能因一次查无记录而再次出款。
        refundReviewReason = amountMismatch || hasRefundAmountMismatch() ? "AMOUNT_MISMATCH" : "RESULT_UNKNOWN";
        status = Constants.PaymentStatus.REFUND_REVIEW;
        nextRefundRetryAt = null;
        touch();
    }

    public void resumeRefund(String expectedNo, long expectedVersion, int expectedAttempt) {
        mustBe(Constants.PaymentStatus.REFUND_REVIEW);
        if (!refundNo.equals(expectedNo) || refundVersion != expectedVersion || refundRetryCount != expectedAttempt) {
            throw new AppException(ResponseCode.PAYMENT_STATUS_INVALID.getCode(), "退款核对信息已变化",
                    ResponseCode.PAYMENT_STATUS_INVALID.getCategory());
        }
        status = Constants.PaymentStatus.REFUNDING;
        nextRefundRetryAt = System.currentTimeMillis();
        touch();
    }

    public void refundFailed(String evidence) {
        mustBe(Constants.PaymentStatus.REFUNDING);
        this.channelResponse = evidence;
        this.status = Constants.PaymentStatus.REFUND_FAILED;
        touch();
    }

    public boolean isPaying() {
        return Constants.PaymentStatus.PAYING.equals(this.status);
    }

    public boolean isSuccess() {
        return Constants.PaymentStatus.SUCCESS.equals(this.status);
    }

    public boolean isRefunded() {
        return Constants.PaymentStatus.REFUNDED.equals(this.status);
    }

    private void mustBe(String expected) {
        if (!expected.equals(this.status)) {
            throw new AppException(
                    ResponseCode.PAYMENT_STATUS_INVALID.getCode(),
                    "支付状态不允许",
                    ResponseCode.PAYMENT_STATUS_INVALID.getCategory());
        }
    }

    private void touch() {
        this.updateTime = Instant.now().getEpochSecond();
    }
}
