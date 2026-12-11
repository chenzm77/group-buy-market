package com.github.chenzm77.payment.infrastructure.adapter.outbox;

import com.github.chenzm77.common.enums.ErrorCategory;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.payment.app.acl.OrderProvider;
import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;
import com.github.chenzm77.payment.domain.payment.repository.PaymentOrderRepository;
import org.junit.jupiter.api.Test;
import com.github.chenzm77.payment.api.dto.CreatePaymentCommandDTO;
import com.github.chenzm77.payment.api.dto.QueryPaymentRequestDTO;
import com.github.chenzm77.payment.app.acl.PayChannelProvider;
import com.github.chenzm77.payment.app.service.PaymentApplicationService;
import com.github.chenzm77.payment.app.service.PaymentTransactions;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PaymentQueryOwnershipTest {
    private final PaymentOrderRepository repository = mock(PaymentOrderRepository.class);
    private final OrderProvider orders = mock(OrderProvider.class);
    private final PayChannelProvider channel = mock(PayChannelProvider.class);
    private final PaymentApplicationService app = new PaymentApplicationService(
            orders, channel, repository, mock(PaymentTransactions.class));

    @Test
    void checksTheActualPaymentOrderEvenWhenQueryUsesPaymentNo() {
        PaymentOrder payment = PaymentOrder.builder().orderId(20L).build();
        when(repository.findByPaymentNo("pay-1")).thenReturn(payment);
        when(orders.getOrderInfo(20L)).thenReturn(OrderProvider.OrderInfo.builder().userId(10L).build());
        assertEquals(20L, app.queryPayment(QueryPaymentRequestDTO.builder().orderId(999L).paymentNo("pay-1").build(), 10L).getOrderId());
        verify(orders).getOrderInfo(20L);
    }

    @Test
    void rejectsAnotherUsersPayment() {
        when(repository.findByOrderId(20L)).thenReturn(PaymentOrder.builder().orderId(20L).build());
        when(orders.getOrderInfo(20L)).thenReturn(OrderProvider.OrderInfo.builder().userId(10L).build());
        AppException error = assertThrows(AppException.class, () -> app.queryPayment(QueryPaymentRequestDTO.builder().orderId(20L).build(), 11L));
        assertEquals(ErrorCategory.FORBIDDEN, error.getCategory());
    }

    @Test
    void paymentCannotStartAfterThePersistedOrderDeadline() {
        when(orders.getOrderInfo(20L)).thenReturn(OrderProvider.OrderInfo.builder()
                .userId(10L).status("CREATED").paymentDeadlineAt(System.currentTimeMillis() - 1000L).build());
        assertThrows(AppException.class, () -> app.createPayment(CreatePaymentCommandDTO.builder().orderId(20L).build(), 10L));
        verifyNoInteractions(channel);
    }

    @Test
    void missingPaymentDoesNotTriggerAnUnnecessaryOrderRead() {
        AppException error = assertThrows(AppException.class, () -> app.queryPayment(QueryPaymentRequestDTO.builder().orderId(20L).build(), 10L));
        assertEquals(ErrorCategory.NOT_FOUND, error.getCategory());
        verifyNoInteractions(orders);
    }
}
