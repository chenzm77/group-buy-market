package com.github.chenzm77.payment.app.service;

import com.github.chenzm77.payment.api.dto.PaymentDecisionDTO;
import com.github.chenzm77.payment.app.acl.PayChannelProvider;
import com.github.chenzm77.payment.app.acl.PayChannelProvider.TradeResult;
import com.github.chenzm77.payment.app.acl.PayChannelProvider.TradeStatus;
import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;
import com.github.chenzm77.payment.domain.payment.repository.PaymentOrderRepository;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import static com.github.chenzm77.payment.api.dto.PaymentDecisionDTO.Status.*;
import static com.github.chenzm77.payment.types.common.Constants.PaymentStatus.CLOSED;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentReconciliationService {
    private static final int BATCH_SIZE = 20;
    private static final long NEVER_OPENED_WINDOW_MS = Duration.ofHours(24).toMillis();
    private final PaymentOrderRepository payments;
    private final PayChannelProvider channel;
    private final PaymentTransactions transactions;

    public void closePayment(Long orderId) {
        if (orderId == null || orderId <= 0) throw new IllegalArgumentException("关闭支付缺少订单号");
        PaymentOrder payment = transactions.requestClose(orderId);
        if (payment == null || !payment.awaitsTradeResult()) return;
        long now = System.currentTimeMillis();
        if (payments.claimPaymentQuery(orderId, now, now + 30_000L)) {
            reconcilePayment(payment, now);
        }
    }

    public PaymentDecisionDTO queryPaymentDecision(Long orderId, long orderDeadlineAt) {
        PaymentOrder payment = payments.findByOrderId(orderId);
        long now = System.currentTimeMillis();
        if (payment == null) {
            // 用户能提交的表单只来自已经提交的支付单。
            return decision(now >= orderDeadlineAt ? UNPAID : UNKNOWN);
        }
        if (!payment.awaitsTradeResult() || (payment.isPaying() && now < payment.getPaymentDeadlineAt())) return decision(payment);
        try {
            return decision(reconcilePayment(payment, now));
        } catch (RuntimeException failure) {
            log.warn("event=payment.close_check.unavailable orderId={} type={}", orderId,
                    failure.getClass().getSimpleName());
            return decision(UNKNOWN);
        }
    }

    public void scanDuePayments() {
        for (Long orderId : payments.findDuePayments(System.currentTimeMillis(), BATCH_SIZE)) {
            try {
                PaymentOrder payment = payments.findByOrderId(orderId);
                if (payment == null || !payment.awaitsTradeResult()) continue;
                long now = System.currentTimeMillis();
                long delay = payment.getQueryCount() < 5 ? 30_000L
                        : Math.min(900_000L, 30_000L * payment.getQueryCount());
                long nextQueryAt = now < payment.getPaymentDeadlineAt()
                        ? Math.min(now + delay, payment.getPaymentDeadlineAt()) : now + delay;
                if (payments.claimPaymentQuery(orderId, now, nextQueryAt)) {
                    PaymentOrder latest = reconcilePayment(payment, now);
                    if (latest.awaitsTradeResult() && now - payment.getPaymentDeadlineAt() >= NEVER_OPENED_WINDOW_MS) {
                        log.warn("event=payment.reconcile.unresolved orderId={} paymentId={}", orderId, payment.getId());
                    }
                }
            } catch (RuntimeException failure) {
                log.warn("event=payment.query.retry orderId={} type={}", orderId, failure.getClass().getSimpleName());
            }
        }
    }

    private PaymentOrder reconcilePayment(PaymentOrder payment, long now) {
        TradeResult result = channel.queryTrade(payment.getPaymentNo());
        if (result.status() == TradeStatus.WAITING && (!payment.isPaying() || now >= payment.getPaymentDeadlineAt())) {
            channel.closeTrade(payment.getPaymentNo());
            result = channel.queryTrade(payment.getPaymentNo());
        }
        return switch (result.status()) {
            case PAID -> transactions.confirmPayment(payment.getOrderId(), result, false);
            case CLOSED -> transactions.closeUnpaid(payment.getOrderId());
            case NOT_FOUND -> {
                // 给尚未在渠道创建交易的表单留出核对期，期间保留补偿能力。
                if (now - payment.getPaymentDeadlineAt() >= NEVER_OPENED_WINDOW_MS) {
                    yield transactions.closeUnpaid(payment.getOrderId());
                }
                yield payments.findByOrderId(payment.getOrderId());
            }
            case WAITING, UNKNOWN -> payments.findByOrderId(payment.getOrderId());
        };
    }

    private PaymentDecisionDTO decision(PaymentOrder payment) {
        if (payment.getPaidAt() != null) {
            return PaymentDecisionDTO.builder().status(PAID).paymentNo(payment.getPaymentNo())
                    .paidAmount(payment.getAmount()).channel(payment.getChannel()).paidAt(payment.getPaidAt()).build();
        }
        return decision(CLOSED.equals(payment.getStatus()) ? UNPAID : UNKNOWN);
    }

    private PaymentDecisionDTO decision(PaymentDecisionDTO.Status status) {
        return PaymentDecisionDTO.builder().status(status).build();
    }
}
