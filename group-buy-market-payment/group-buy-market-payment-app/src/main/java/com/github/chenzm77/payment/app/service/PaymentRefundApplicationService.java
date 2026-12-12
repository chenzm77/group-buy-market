package com.github.chenzm77.payment.app.service;

import com.github.chenzm77.payment.api.dto.RefundReviewDTO;
import com.github.chenzm77.payment.api.dto.ListRefundReviewsRequestDTO;
import com.github.chenzm77.payment.api.dto.RetryReviewedRefundDTO;
import com.github.chenzm77.payment.api.dto.RefundPaymentCommandDTO;
import com.github.chenzm77.payment.api.dto.RefundPaymentResponseDTO;
import com.github.chenzm77.payment.app.acl.PayChannelProvider;
import com.github.chenzm77.payment.app.acl.PayChannelProvider.RefundResult;
import com.github.chenzm77.payment.app.acl.PayChannelProvider.RefundStatus;
import com.github.chenzm77.payment.app.integration.inbound.command.RefundPaymentCommandMessage;
import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;
import com.github.chenzm77.payment.domain.payment.repository.PaymentOrderRepository;
import com.github.chenzm77.payment.types.enums.ResponseCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import static com.github.chenzm77.payment.app.service.PaymentApplicationService.failure;
import static com.github.chenzm77.payment.types.common.Constants.PaymentStatus.REFUNDING;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentRefundApplicationService {
    private static final int BATCH_SIZE = 20;
    private final PaymentTransactions transactions;
    private final PaymentOrderRepository payments;
    private final PayChannelProvider channel;

    public RefundPaymentResponseDTO refundPayment(RefundPaymentCommandDTO request) {
        PaymentOrder accepted = transactions.requestRefund(request.getOrderId(), request.getRefundNo(), request.getRefundSource(),
                request.getRefundAmount(), request.getRefundReason(), request.getRefundVersion());
        processRefund(accepted.getOrderId());
        PaymentOrder payment = payments.findByOrderId(accepted.getOrderId());
        return RefundPaymentResponseDTO.builder().paymentId(payment.getId()).orderId(payment.getOrderId())
                .paymentNo(payment.getPaymentNo()).status(payment.getStatus()).channelOrderNo(payment.getChannelOrderNo()).build();
    }

    public void handleRefundPayment(RefundPaymentCommandMessage message) {
        if (message.getRefundAmount() == null) throw failure(ResponseCode.INVALID_PARAMETER);
        PaymentOrder accepted = transactions.requestRefund(message.getOrderId(), message.getRefundNo(), message.getRefundSource(),
                message.getRefundAmount(), message.getRefundReason(), message.getRefundVersion());
        processRefund(accepted.getOrderId());
    }

    public void scanDueRefunds() {
        for (Long orderId : payments.findDueRefunds(System.currentTimeMillis(), BATCH_SIZE)) {
            processRefund(orderId);
        }
    }

    private void processRefund(Long orderId) {
        try {
            PaymentOrder payment = payments.findByOrderId(orderId);
            if (payment == null || !REFUNDING.equals(payment.getStatus())) return;
            long now = System.currentTimeMillis();
            long delay = Math.min(900_000L, 60_000L * (payment.getRefundRetryCount() + 1L));
            if (!payments.claimRefundAttempt(orderId, now, now + delay)) return;
            payment = payments.findByOrderId(orderId);
            if (!REFUNDING.equals(payment.getStatus())) return;
            int attempt = payment.getRefundRetryCount();

            RefundResult result;
            try {
                result = reconcileRefund(payment, attempt);
            } catch (RuntimeException unavailable) {
                log.warn("退款渠道结果未知 orderId={} attempt={}", orderId, attempt, unavailable);
                result = new RefundResult(RefundStatus.UNKNOWN, null, null, null);
            }
            transactions.finishRefund(orderId, payment.getRefundNo(), payment.getRefundVersion(), result, attempt);
        } catch (RuntimeException failure) {
            log.warn("event=payment.refund.retry orderId={}", orderId, failure);
        }
    }

    private RefundResult reconcileRefund(PaymentOrder payment, int attempt) {
        RefundResult query = channel.queryRefund(payment.getPaymentNo(), payment.getRefundNo());
        if (query.status() != RefundStatus.NOT_FOUND || payment.hasRefundAmountMismatch()) return query;
        RefundResult issued = issueRefund(payment);
        if (issued.status() != RefundStatus.REJECTED || attempt == 1) return issued;

        // 曾有不确定尝试：拒绝的是本次请求。查无记录不足以否定历史到账，交由核对流程。
        RefundResult verified = channel.queryRefund(payment.getPaymentNo(), payment.getRefundNo());
        if (verified.status() == RefundStatus.NOT_FOUND) {
            return new RefundResult(RefundStatus.UNKNOWN, null, null, issued.evidence());
        }
        return verified;
    }

    public java.util.List<RefundReviewDTO> listRefundReviews(ListRefundReviewsRequestDTO request) {
        long after = request == null || request.getAfterOrderId() == null ? 0 : request.getAfterOrderId();
        int limit = request == null || request.getLimit() == null ? BATCH_SIZE : request.getLimit();
        if (after < 0 || limit < 1 || limit > 100) throw failure(ResponseCode.INVALID_PARAMETER);
        return payments.findRefundReviews(after, limit).stream().map(payment -> new RefundReviewDTO(
                payment.getOrderId(), payment.getPaymentNo(), payment.getRefundNo(), payment.getRefundSource(),
                payment.getAmount(), payment.getRefundVersion(), payment.getRefundRetryCount(),
                payment.getRefundReviewReason(), payment.getUpdateTime()))
                .toList();
    }

    public void retryReviewedRefund(RetryReviewedRefundDTO request) {
        if (request == null || request.getOrderId() == null || request.getRefundNo() == null
                || request.getExpectedAttempt() <= 0 || request.getRefundVersion() <= 0) {
            throw failure(ResponseCode.INVALID_PARAMETER);
        }
        transactions.resumeRefund(request.getOrderId(), request.getRefundNo(), request.getRefundVersion(),
                request.getExpectedAttempt());
        processRefund(request.getOrderId());
    }

    private RefundResult issueRefund(PaymentOrder payment) {
        return channel.refund(payment.getPaymentNo(), payment.getAmount(), payment.getRefundNo(), payment.getRefundReason());
    }
}
