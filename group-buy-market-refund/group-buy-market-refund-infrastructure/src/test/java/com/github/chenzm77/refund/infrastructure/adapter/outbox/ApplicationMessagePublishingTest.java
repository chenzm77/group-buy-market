package com.github.chenzm77.refund.infrastructure.adapter.outbox;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.refund.api.dto.ApplyRefundCommandDTO;
import com.github.chenzm77.refund.api.dto.QueryRefundRequestDTO;
import com.github.chenzm77.refund.app.acl.OrderProvider;
import com.github.chenzm77.refund.app.integration.inbound.event.FulfillmentCancellationResultMessage;
import com.github.chenzm77.refund.app.integration.inbound.event.PaymentRefundFailedEventMessage;
import com.github.chenzm77.refund.app.integration.inbound.event.PaymentRefundedEventMessage;
import com.github.chenzm77.refund.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.refund.app.service.*;
import com.github.chenzm77.refund.domain.refund.model.aggregate.RefundOrder;
import com.github.chenzm77.refund.domain.refund.model.valueobject.RefundType;
import com.github.chenzm77.refund.domain.refund.repository.RefundOrderRepository;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ApplicationMessagePublishingTest {
    private final RefundOrderRepository refunds = mock(RefundOrderRepository.class);
    private final IntegrationMessagePublisher messages = mock(IntegrationMessagePublisher.class);
    private final OrderProvider orders = mock(OrderProvider.class);
    private final RefundProcessingService processing = new RefundProcessingService(refunds, messages);
    private final RefundApplicationService app = new RefundApplicationService(refunds, orders, processing);

    @Test
    void ownershipAndOrderStageAreCheckedBeforeOpeningRefund() {
        when(orders.getOwnedOrder(101L, 9L)).thenReturn(new OrderProvider.OrderSnapshot(101L, 9L, 900L, "CREATED"));
        var request = ApplyRefundCommandDTO.builder().orderId(101L).build();
        assertThrows(AppException.class, () -> app.applyForRefundOrder(request, 9L));
        when(refunds.findByOrderId(101L)).thenReturn(
                RefundOrder.create(101L, 9L, 900L, "reason", RefundType.RETURN_AND_REFUND));
        assertThrows(AppException.class, () -> app.queryRefund(QueryRefundRequestDTO.builder().orderId(101L).build(), 8L));
        assertThrows(AppException.class, () -> app.applyForRefundOrder(request, 8L));
        verify(refunds, never()).saveIfAbsent(any());
        verifyNoInteractions(messages);
    }

    @Test
    void successfulCancellationRequestsFundsOnceAndLateFailureCannotOverrideRetry() {
        RefundOrder refund = RefundOrder.create(101L, 9L, 900L, "reason", RefundType.BEFORE_SHIPMENT_REFUND);
        String refundNo = refund.getRefundNo();
        when(refunds.lockByRefundNo(refundNo)).thenReturn(refund);
        var cancellation = new FulfillmentCancellationResultMessage(101L, refundNo, 1L, "CANCELED", 1000L);
        processing.handleCancellationResult(cancellation, true);
        processing.handleCancellationResult(cancellation, true);
        verify(messages).publish(eq("payment.command.topic"), eq("RefundPayment"), any(),
                eq("101"), eq("RefundPayment:" + refundNo + ":2"), eq("101"));

        var failure = new PaymentRefundFailedEventMessage(101L, refundNo, "AFTER_SALES", 900L, 2L, "REJECTED", 1000L);
        processing.handlePaymentRefundFailed(failure);
        assertEquals("FAILED", refund.getStatus());
        refund.retry(3L);
        processing.handlePaymentRefundFailed(failure);
        assertEquals("REFUNDING", refund.getStatus());
        var success = PaymentRefundedEventMessage.builder().refundNo(refundNo).refundSource("AFTER_SALES").orderId(101L)
                .paymentNo("P1").refundAmount(900L).refundedAt(1786000000000L).build();
        processing.handlePaymentRefunded(success);
        processing.handlePaymentRefunded(success);
        assertEquals("SUCCESS", refund.getStatus());
        verify(messages).publish(eq("refund.event.topic"), eq("RefundStatusChanged"), any(),
                eq("101"), eq("RefundStatusChanged:" + refundNo + ":5"), eq("101"));
    }

    @Test
    void systemRefundResultsDoNotLookUpAnAfterSalesCase() {
        processing.handlePaymentRefunded(PaymentRefundedEventMessage.builder()
                .orderId(101L).refundNo("SYS_101").refundSource("ORDER").build());
        processing.handlePaymentRefundFailed(PaymentRefundFailedEventMessage.builder()
                .orderId(101L).refundNo("SYS_101").refundSource("ORDER").build());
        verifyNoInteractions(refunds, messages);
    }

    @Test
    void shippedOrderCanSwitchToReturnOnlyAfterArrival() {
        RefundOrder refund = RefundOrder.create(101L, 9L, 900L, "reason", RefundType.BEFORE_SHIPMENT_REFUND);
        when(refunds.lockByRefundNo(refund.getRefundNo())).thenReturn(refund);
        var cancellation = new FulfillmentCancellationResultMessage(101L, refund.getRefundNo(), 1L, "SHIPPED", 1000L);
        processing.handleCancellationResult(cancellation, false);
        when(refunds.findByOrderId(101L)).thenReturn(refund);
        when(refunds.lockByOrderId(101L)).thenReturn(refund);
        when(orders.getOwnedOrder(101L, 9L)).thenReturn(new OrderProvider.OrderSnapshot(101L, 9L, 900L, "SHIPPED"),
                new OrderProvider.OrderSnapshot(101L, 9L, 900L, "ARRIVED"));

        var request = ApplyRefundCommandDTO.builder().orderId(101L).build();
        assertEquals("CANCEL_REJECTED", app.applyForRefundOrder(request, 9L).getStatus());
        assertEquals("APPLIED", app.applyForRefundOrder(request, 9L).getStatus());
        verify(messages, never()).publish(eq("payment.command.topic"), anyString(), any(), anyString(), anyString(), anyString());
    }
}
