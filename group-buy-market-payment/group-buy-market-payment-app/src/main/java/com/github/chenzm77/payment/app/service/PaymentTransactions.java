package com.github.chenzm77.payment.app.service;

import com.github.chenzm77.payment.app.acl.PayChannelProvider.RefundResult;
import com.github.chenzm77.payment.app.acl.PayChannelProvider.RefundStatus;
import com.github.chenzm77.payment.app.acl.PayChannelProvider.TradeResult;
import com.github.chenzm77.payment.app.acl.PayChannelProvider.TradeStatus;
import com.github.chenzm77.payment.app.integration.outbound.event.PaymentRefundedEvent;
import com.github.chenzm77.payment.app.integration.outbound.event.PaymentRefundFailedEvent;
import com.github.chenzm77.payment.app.integration.outbound.event.PaymentSucceededEvent;
import com.github.chenzm77.payment.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;
import com.github.chenzm77.payment.domain.payment.repository.PaymentOrderRepository;
import com.github.chenzm77.payment.types.enums.ResponseCode;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.github.chenzm77.payment.app.service.PaymentApplicationService.failure;
import static com.github.chenzm77.payment.types.common.Constants.MqTag.PAYMENT_REFUNDED;
import static com.github.chenzm77.payment.types.common.Constants.MqTag.PAYMENT_SUCCEEDED;
import static com.github.chenzm77.payment.types.common.Constants.MqTopic.PAYMENT_EVENT;
import static com.github.chenzm77.payment.types.common.Constants.PaymentStatus.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentTransactions {
    private static final int MAX_AUTOMATIC_REFUND_ATTEMPTS = 5;

    private final PaymentOrderRepository payments;
    private final IntegrationMessagePublisher outbox;

    @Transactional
    public PaymentOrder confirmPayment(Long orderId, TradeResult trade, boolean callback) {
        PaymentOrder payment = lock(orderId);
        if (trade.status() != TradeStatus.PAID || !payment.getPaymentNo().equals(trade.paymentNo())
                || trade.channelOrderNo() == null || trade.channelOrderNo().isBlank()
                || (payment.getChannelOrderNo() != null && !payment.getChannelOrderNo().equals(trade.channelOrderNo()))) {
            throw failure(ResponseCode.PAYMENT_STATUS_INVALID);
        }
        if (!payment.getAmount().equals(trade.amount())) throw failure(ResponseCode.AMOUNT_NOT_MATCH);
        if (payment.getPaidAt() != null) {
            log.debug("event=payment.callback.reused orderId={} paymentId={}", orderId, payment.getId());
            return payment;
        }
        if (trade.paidAt() == null || trade.paidAt() <= 0) throw failure(ResponseCode.CHANNEL_CALL_FAILED);
        String previous = payment.getStatus();
        payment.success(trade.channelOrderNo(), trade.evidence(), trade.paidAt(), callback);
        update(payment, previous);
        String key = String.valueOf(orderId);
        outbox.publish(PAYMENT_EVENT, PAYMENT_SUCCEEDED,
                new PaymentSucceededEvent(orderId, payment.getPaymentNo(), payment.getAmount(), payment.getChannel(), payment.getPaidAt()),
                key, PAYMENT_SUCCEEDED + ":" + payment.getPaymentNo(), key);
        log.info("event=payment.succeeded.staged orderId={} paymentId={}", orderId, payment.getId());
        return payment;
    }

    /** 先持久化关闭意图，即使调用渠道时进程退出，查单任务也会接手。 */
    @Transactional
    public PaymentOrder requestClose(Long orderId) {
        PaymentOrder payment = payments.lockByOrderId(orderId);
        if (payment != null && payment.isPaying()) {
            payment.requestClose();
            update(payment, PAYING);
        }
        return payment;
    }

    @Transactional
    public PaymentOrder closeUnpaid(Long orderId) {
        PaymentOrder payment = lock(orderId);
        if (!payment.awaitsTradeResult()) return payment;
        String previous = payment.getStatus();
        payment.close();
        update(payment, previous);
        return payment;
    }

    @Transactional
    public PaymentOrder requestRefund(Long orderId, String refundNo, String refundSource, Long amount, String reason, long refundVersion) {
        if (orderId == null || amount == null || refundVersion <= 0 || refundNo == null || !refundNo.matches("[A-Za-z0-9_-]{1,64}")
                || (!"ORDER".equals(refundSource) && !"AFTER_SALES".equals(refundSource))
                || (reason != null && reason.length() > 1024)) {
            throw failure(ResponseCode.INVALID_PARAMETER);
        }
        PaymentOrder payment = lock(orderId);
        if (!payment.getAmount().equals(amount)) throw failure(ResponseCode.AMOUNT_NOT_MATCH);
        if (payment.getRefundNo() != null) {
            if (!payment.getRefundNo().equals(refundNo) || !Objects.equals(payment.getRefundSource(), refundSource)) {
                throw failure(ResponseCode.PAYMENT_STATUS_INVALID);
            }
            if (!REFUND_FAILED.equals(payment.getStatus()) || refundVersion <= payment.getRefundVersion()) return payment;
        }
        String previous = payment.getStatus();
        payment.refunding(refundNo, refundSource, refundVersion, reason, System.currentTimeMillis());
        update(payment, previous);
        return payment;
    }

    @Transactional
    public void resumeRefund(Long orderId, String refundNo, long version, int attempt) {
        PaymentOrder payment = lock(orderId);
        payment.resumeRefund(refundNo, version, attempt);
        update(payment, REFUND_REVIEW);
    }

    @Transactional
    public void finishRefund(Long orderId, String refundNo, long refundVersion, RefundResult result, int attempt) {
        PaymentOrder payment = lock(orderId);
        if (!Objects.equals(refundNo, payment.getRefundNo())) return;
        String previous = payment.getStatus();
        // 同一流水的确凿到账证据优先于超时转人工；非成功结果只能结束自己的尝试。
        boolean confirmed = result.status() == RefundStatus.SUCCEEDED && payment.getAmount().equals(result.amount());
        if (confirmed) {
            if (!REFUNDING.equals(previous) && !REFUND_REVIEW.equals(previous)) return;
        } else if (!REFUNDING.equals(previous) || payment.getRefundVersion() != refundVersion
                || payment.getRefundRetryCount() != attempt) {
            return;
        }
        if (result.status() == RefundStatus.REJECTED) {
            payment.refundFailed(result.evidence());
            update(payment, REFUNDING);
            String key = orderId.toString();
            outbox.publish(PAYMENT_EVENT, com.github.chenzm77.payment.types.common.Constants.MqTag.PAYMENT_REFUND_FAILED,
                    new PaymentRefundFailedEvent(orderId, refundNo, payment.getRefundSource(), payment.getAmount(), refundVersion,
                            "CHANNEL_REFUND_REJECTED", System.currentTimeMillis()),
                    key, "PaymentRefundFailed:" + refundNo + ":" + refundVersion, key);
            log.error("event=payment.refund.rejected orderId={} refundNo={}", orderId, refundNo);
            return;
        }
        if (!confirmed) {
            // 渠道报告成功但金额不符，立即停下核对，不再自动发起退款。
            boolean amountMismatch = result.status() == RefundStatus.SUCCEEDED;
            if (attempt >= MAX_AUTOMATIC_REFUND_ATTEMPTS || amountMismatch || payment.hasRefundAmountMismatch()) {
                payment.requireRefundReview(amountMismatch);
                update(payment, REFUNDING);
                log.error("event=payment.refund.review orderId={} refundNo={} attempt={}", orderId, refundNo, attempt);
            }
            return;
        }
        payment.refunded(result.evidence(), result.refundedAt() == null ? System.currentTimeMillis() : result.refundedAt());
        update(payment, previous);
        String key = String.valueOf(orderId);
        outbox.publish(PAYMENT_EVENT, PAYMENT_REFUNDED, new PaymentRefundedEvent(refundNo, payment.getRefundSource(), orderId,
                payment.getPaymentNo(), payment.getAmount(), payment.getRefundedAt()),
                key, PAYMENT_REFUNDED + ":" + refundNo, key);
        log.info("event=payment.refunded.staged orderId={} refundNo={}", orderId, refundNo);
    }

    private PaymentOrder lock(Long orderId) {
        PaymentOrder payment = payments.lockByOrderId(orderId);
        if (payment == null) throw failure(ResponseCode.PAYMENT_NOT_FOUND);
        return payment;
    }

    private void update(PaymentOrder payment, String previousStatus) {
        if (!payments.updateState(payment, previousStatus)) throw failure(ResponseCode.PAYMENT_STATUS_INVALID);
    }
}
