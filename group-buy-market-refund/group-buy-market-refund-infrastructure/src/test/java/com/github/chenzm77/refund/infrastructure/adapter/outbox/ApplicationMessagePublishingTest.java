package com.github.chenzm77.refund.infrastructure.adapter.outbox;

import com.github.chenzm77.refund.api.v1_0_0.dto.*;
import com.github.chenzm77.refund.app.integration.inbound.command.CreateSystemRefundCommandMessage;
import com.github.chenzm77.refund.app.integration.inbound.event.PaymentRefundedEventMessage;
import com.github.chenzm77.refund.app.integration.outbound.command.RefundPaymentCommand;
import com.github.chenzm77.refund.app.integration.outbound.event.*;
import com.github.chenzm77.refund.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.refund.app.service.RefundApplicationService;
import com.github.chenzm77.refund.domain.refund.model.aggregate.RefundOrder;
import com.github.chenzm77.refund.domain.service.RefundDomainService;
import com.github.chenzm77.refund.types.common.Constants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ApplicationMessagePublishingTest {
    private RefundDomainService domain;
    private IntegrationMessagePublisher messages;
    private RefundApplicationService app;
    private RefundOrder order;

    @BeforeEach
    void setUp() {
        domain = mock(RefundDomainService.class);
        messages = mock(IntegrationMessagePublisher.class);
        app = new RefundApplicationService();
        ReflectionTestUtils.setField(app, "refundDomainService", domain);
        ReflectionTestUtils.setField(app, "integrationMessagePublisher", messages);
        order = RefundOrder.builder().id(1L).refundNo("R1").orderId(101L).userId(9L).reason("reason").build();
    }

    @Test
    void lifecycleEventsKeepTopicsTagsPayloadsAndUseRefundNumberForDedup() {
        when(domain.applyForUser(101L, 9L, "reason")).thenReturn(order);
        when(domain.approve(1L, 8L)).thenReturn(order);
        when(domain.reject(1L, "reason")).thenReturn(order);
        when(domain.successByRefundNo("R1")).thenReturn(order);

        app.applyForRefundOrder(ApplyRefundCommandDTO.builder().orderId(101L).reason("reason").build(), 9L);
        app.approveRefund(ApproveRefundCommandDTO.builder().refundId(1L).approveUserId(8L).build());
        app.rejectRefund(RejectRefundCommandDTO.builder().refundId(1L).rejectReason("reason").build());
        app.handlePaymentRefunded(PaymentRefundedEventMessage.builder().refundNo("R1").build());

        verifyEvent(Constants.MqTag.REFUND_APPLIED, RefundAppliedEvent.class);
        verifyEvent(Constants.MqTag.REFUND_APPROVED, RefundApprovedEvent.class);
        verifyEvent(Constants.MqTag.REFUND_REJECTED, RefundRejectedEvent.class);
        verifyEvent(Constants.MqTag.REFUND_SUCCEEDED, RefundSucceededEvent.class);
        verifyNoMoreInteractions(messages);
    }

    @Test
    void userRefundCommandUsesStableRefundNumber() {
        when(domain.execute(1L, null)).thenReturn(order);
        app.executeRefund(ExecuteRefundCommandDTO.builder().refundId(1L).build());
        verifyCommand();
    }

    @Test
    void systemRefundCommandUsesSameDedupRule() {
        when(domain.apply(101L, 9L, "reason")).thenReturn(order);
        when(domain.approve(1L, Constants.SYSTEM_USER_ID)).thenReturn(order);
        app.handleCreateSystemRefund(CreateSystemRefundCommandMessage.builder()
                .orderId(101L).userId(9L).reason("reason").build());
        verifyCommand();
    }

    @Test
    void existingSystemRefundStillDoesNotPublishAgain() {
        when(domain.findByOrderId(101L)).thenReturn(order);
        app.handleCreateSystemRefund(CreateSystemRefundCommandMessage.builder().orderId(101L).build());
        verifyNoInteractions(messages);
    }

    private void verifyEvent(String tag, Class<?> payloadType) {
        verify(messages).publish(eq(Constants.MqTopic.REFUND_EVENT), eq(tag),
                isA(payloadType), eq("101"), eq(tag + ":R1"), eq("101"));
    }

    private void verifyCommand() {
        verify(messages).publish(eq(Constants.MqTopic.PAYMENT_COMMAND), eq(Constants.MqTag.REFUND_PAYMENT),
                isA(RefundPaymentCommand.class), eq("101"), eq("RefundPayment:R1"), eq("101"));
    }
}
