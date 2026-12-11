package com.github.chenzm77.payment.domain.service.impl;

import com.github.chenzm77.common.enums.ErrorCategory;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.payment.domain.acl.OrderProvider;
import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;
import com.github.chenzm77.payment.domain.payment.repository.PaymentOrderRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PaymentQueryOwnershipTest {
    private final PaymentOrderRepository repository = mock(PaymentOrderRepository.class);
    private final OrderProvider orders = mock(OrderProvider.class);
    private final PaymentDomainServiceImpl domain = new PaymentDomainServiceImpl();

    PaymentQueryOwnershipTest() {
        ReflectionTestUtils.setField(domain, "paymentOrderRepository", repository);
        ReflectionTestUtils.setField(domain, "orderProvider", orders);
    }

    @Test
    void checksTheActualPaymentOrderEvenWhenQueryUsesPaymentNo() {
        PaymentOrder payment = PaymentOrder.builder().orderId(20L).build();
        when(repository.findByPaymentNo("pay-1")).thenReturn(payment);
        when(orders.getOrderInfo(20L)).thenReturn(OrderProvider.OrderInfo.builder().userId(10L).build());
        assertSame(payment, domain.getUserPayment(999L, "pay-1", 10L));
        verify(orders).getOrderInfo(20L);
    }

    @Test
    void rejectsAnotherUsersPayment() {
        when(repository.findByOrderId(20L)).thenReturn(PaymentOrder.builder().orderId(20L).build());
        when(orders.getOrderInfo(20L)).thenReturn(OrderProvider.OrderInfo.builder().userId(10L).build());
        AppException error = assertThrows(AppException.class, () -> domain.getUserPayment(20L, null, 11L));
        assertEquals(ErrorCategory.FORBIDDEN, error.getCategory());
    }

    @Test
    void paymentCannotStartAfterThePersistedOrderDeadline() {
        when(orders.getOrderInfo(20L)).thenReturn(OrderProvider.OrderInfo.builder()
                .userId(10L).status("CREATED").paymentDeadlineAt(System.currentTimeMillis() - 1000L).build());
        assertThrows(AppException.class, () -> domain.createPayment(20L, "ALIPAY", 10L));
        verifyNoInteractions(repository);
    }

    @Test
    void missingPaymentDoesNotTriggerAnUnnecessaryOrderRead() {
        AppException error = assertThrows(AppException.class, () -> domain.getUserPayment(20L, null, 10L));
        assertEquals(ErrorCategory.NOT_FOUND, error.getCategory());
        verifyNoInteractions(orders);
    }
}
