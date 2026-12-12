package com.github.chenzm77.payment.infrastructure.adapter.outbox;

import com.github.chenzm77.payment.app.acl.PayChannelProvider.RefundResult;
import com.github.chenzm77.payment.app.acl.PayChannelProvider.RefundStatus;
import com.github.chenzm77.payment.app.acl.PayChannelProvider.TradeResult;
import com.github.chenzm77.payment.app.acl.PayChannelProvider.TradeStatus;
import com.github.chenzm77.payment.app.integration.outbound.event.PaymentRefundedEvent;
import com.github.chenzm77.payment.app.integration.outbound.event.PaymentSucceededEvent;
import com.github.chenzm77.payment.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.payment.app.service.PaymentTransactions;
import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;
import com.github.chenzm77.payment.domain.payment.repository.PaymentOrderRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ApplicationMessagePublishingTest {
    private static final long CHANNEL_TIME = 1786000000000L;
    private final PaymentOrderRepository repository = mock(PaymentOrderRepository.class);
    private final IntegrationMessagePublisher messages = mock(IntegrationMessagePublisher.class);
    private final PaymentTransactions transactions = new PaymentTransactions(repository, messages);

    @Test
    void paymentCallbackAndQueryUseTheSameStableEventAndDedupKey() {
        PaymentOrder order = payment("PAYING");
        when(repository.lockByOrderId(101L)).thenReturn(order);
        when(repository.updateState(order, "PAYING")).thenReturn(true);
        var trade = new TradeResult(TradeStatus.PAID, "P1", "A1", 900L, CHANNEL_TIME, "{}");

        transactions.confirmPayment(101L, trade, true);
        transactions.confirmPayment(101L, trade, false);

        var event = ArgumentCaptor.forClass(PaymentSucceededEvent.class);
        verify(messages).publish(eq("payment.event.topic"), eq("PaymentSucceeded"),
                event.capture(), eq("101"), eq("PaymentSucceeded:P1"), eq("101"));
        assertEquals(CHANNEL_TIME, event.getValue().getPaidAt());
        assertEquals(900L, event.getValue().getPaidAmount());
    }

    @Test
    void refundCompletionPublishesAmountAndTimestampExactlyOnce() {
        PaymentOrder order = payment("REFUNDING");
        order.setRefundNo("R1");
        order.setRefundSource("ORDER");
        when(repository.lockByOrderId(101L)).thenReturn(order);
        when(repository.updateState(order, "REFUNDING")).thenReturn(true);
        var result = new RefundResult(RefundStatus.SUCCEEDED, 900L, CHANNEL_TIME, "{}");

        transactions.finishRefund(101L, "R1", 1L, result, 1);
        transactions.finishRefund(101L, "R1", 1L, result, 2);

        var event = ArgumentCaptor.forClass(PaymentRefundedEvent.class);
        verify(messages).publish(eq("payment.event.topic"), eq("PaymentRefunded"),
                event.capture(), eq("101"), eq("PaymentRefunded:R1"), eq("101"));
        assertEquals("ORDER", event.getValue().getRefundSource());
        assertEquals(900L, event.getValue().getRefundAmount());
        assertEquals(CHANNEL_TIME, event.getValue().getRefundedAt());
    }

    private PaymentOrder payment(String status) {
        return PaymentOrder.builder().orderId(101L).paymentNo("P1").amount(900L).channel("ALIPAY").status(status).build();
    }
}
