package com.github.chenzm77.payment.infrastructure.adapter.outbox;

import com.github.chenzm77.payment.api.dto.AlipayNotifyCommandDTO;
import com.github.chenzm77.payment.api.dto.RefundPaymentCommandDTO;
import com.github.chenzm77.payment.app.integration.outbound.event.PaymentRefundedEvent;
import com.github.chenzm77.payment.app.integration.outbound.event.PaymentSucceededEvent;
import com.github.chenzm77.payment.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.payment.app.service.PaymentApplicationService;
import com.github.chenzm77.payment.domain.payment.model.PayNotifyResult;
import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;
import com.github.chenzm77.payment.domain.service.PaymentDomainService;
import com.github.chenzm77.payment.types.common.Constants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ApplicationMessagePublishingTest {
    private PaymentDomainService domain;
    private IntegrationMessagePublisher messages;
    private PaymentApplicationService app;

    @BeforeEach
    void setUp() {
        domain = mock(PaymentDomainService.class);
        messages = mock(IntegrationMessagePublisher.class);
        app = new PaymentApplicationService();
        ReflectionTestUtils.setField(app, "paymentDomainService", domain);
        ReflectionTestUtils.setField(app, "integrationMessagePublisher", messages);
    }

    @Test
    void paymentCallbackPublishesSameContractWithStableBusinessKeys() {
        PaymentOrder order = PaymentOrder.builder().orderId(101L).paymentNo("P1").build();
        when(domain.handleAlipayNotify(anyMap())).thenReturn(new PayNotifyResult(order, true));
        app.handleAlipayNotify(AlipayNotifyCommandDTO.builder().params(Map.of("trade_status", "TRADE_SUCCESS")).build());
        verify(messages).publish(eq(Constants.MqTopic.PAYMENT_EVENT), eq(Constants.MqTag.PAYMENT_SUCCEEDED),
                isA(PaymentSucceededEvent.class), eq("101"), eq("PaymentSucceeded:P1"), eq("101"));
    }

    @Test
    void unchangedCallbackStillDoesNotPublish() {
        when(domain.handleAlipayNotify(anyMap())).thenReturn(new PayNotifyResult(new PaymentOrder(), false));
        app.handleAlipayNotify(AlipayNotifyCommandDTO.builder().params(Map.of()).build());
        verifyNoInteractions(messages);
    }

    @Test
    void firstRefundUsesRefundNumberForDedup() {
        when(domain.getByOrderId(101L)).thenReturn(PaymentOrder.builder().status(Constants.PaymentStatus.SUCCESS).build());
        when(domain.refundPayment(101L, "R1", "reason")).thenReturn(
                PaymentOrder.builder().orderId(101L).paymentNo("P1").status(Constants.PaymentStatus.REFUNDED).build());
        app.refundPayment(RefundPaymentCommandDTO.builder().orderId(101L).refundNo("R1").refundReason("reason").build());
        verify(messages).publish(eq(Constants.MqTopic.PAYMENT_EVENT), eq(Constants.MqTag.PAYMENT_REFUNDED),
                isA(PaymentRefundedEvent.class), eq("101"), eq("PaymentRefunded:R1"), eq("101"));
    }

    @Test
    void alreadyRefundedStillDoesNotPublish() {
        PaymentOrder order = PaymentOrder.builder().orderId(101L).status(Constants.PaymentStatus.REFUNDED).build();
        when(domain.getByOrderId(101L)).thenReturn(order);
        when(domain.refundPayment(101L, "R1", "reason")).thenReturn(order);
        app.refundPayment(RefundPaymentCommandDTO.builder().orderId(101L).refundNo("R1").refundReason("reason").build());
        verifyNoInteractions(messages);
    }
}
