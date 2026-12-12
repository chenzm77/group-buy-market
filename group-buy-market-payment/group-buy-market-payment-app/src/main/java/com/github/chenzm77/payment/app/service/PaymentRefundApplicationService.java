package com.github.chenzm77.payment.app.service;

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

            // 人工重试也沿用原流水，始终先核对渠道，避免再次发起已经成功的退款。
            RefundResult result = channel.queryRefund(payment.getPaymentNo(), payment.getRefundNo());
            if (result.status() == RefundStatus.NOT_FOUND) result = issueRefund(payment);
            if (result.status() == RefundStatus.REJECTED && attempt > 1) {
                // 首次调用可能已发生资金变动。查询与重试的终态冲突留给下一轮核对和告警。
                result = channel.queryRefund(payment.getPaymentNo(), payment.getRefundNo());
            }
            transactions.finishRefund(orderId, payment.getRefundNo(), payment.getRefundVersion(), result, attempt);
            if (result.status() != RefundStatus.SUCCEEDED && attempt >= 5) {
                log.warn("event=payment.refund.unresolved orderId={} refundNo={} attempt={}",
                        orderId, payment.getRefundNo(), attempt);
            }
        } catch (RuntimeException failure) {
            log.warn("event=payment.refund.retry orderId={} type={}", orderId, failure.getClass().getSimpleName());
        }
    }

    private RefundResult issueRefund(PaymentOrder payment) {
        return channel.refund(payment.getPaymentNo(), payment.getAmount(), payment.getRefundNo(), payment.getRefundReason());
    }
}
