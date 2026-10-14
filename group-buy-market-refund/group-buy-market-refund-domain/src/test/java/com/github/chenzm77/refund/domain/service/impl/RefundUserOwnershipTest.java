package com.github.chenzm77.refund.domain.service.impl;

import com.github.chenzm77.common.enums.ErrorCategory;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.refund.domain.acl.OrderProvider;
import com.github.chenzm77.refund.domain.refund.model.aggregate.RefundOrder;
import com.github.chenzm77.refund.domain.refund.repository.RefundOrderRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RefundUserOwnershipTest {
    private final RefundOrderRepository repository = mock(RefundOrderRepository.class);
    private final OrderProvider orders = mock(OrderProvider.class);
    private final RefundDomainServiceImpl domain = new RefundDomainServiceImpl();

    RefundUserOwnershipTest() {
        ReflectionTestUtils.setField(domain, "refundOrderRepository", repository);
        ReflectionTestUtils.setField(domain, "orderProvider", orders);
    }

    @Test
    void userApplicationChecksOrderOwnershipBeforeCreatingRefund() {
        RefundOrder existing = RefundOrder.builder().userId(10L).build();
        when(repository.findByOrderId(20L)).thenReturn(existing);
        assertSame(existing, domain.applyForUser(20L, 10L, "退货"));
        verify(orders).assertOrderOwner(20L, 10L);
    }

    @Test
    void deniedOrderApplicationDoesNotCreateRefund() {
        doThrow(new AppException("5003", "无权访问", ErrorCategory.FORBIDDEN))
                .when(orders).assertOrderOwner(20L, 11L);
        assertThrows(AppException.class, () -> domain.applyForUser(20L, 11L, "退货"));
        verifyNoInteractions(repository);
    }

    @Test
    void anotherUsersRefundCannotBeReadOrShipped() {
        RefundOrder refund = RefundOrder.builder().id(7L).userId(10L).status("APPROVED").build();
        when(repository.findById(7L)).thenReturn(refund);
        assertEquals(ErrorCategory.FORBIDDEN, assertThrows(AppException.class,
                () -> domain.getForUser(7L, null, 11L)).getCategory());
        assertThrows(AppException.class, () -> domain.shipGoods(7L, null, "物流", "运单", 11L));
        verify(repository, never()).update(any());
        assertEquals("APPROVED", refund.getStatus());
    }

    @Test
    void systemRefundStillUsesInternalPathWithoutInteractiveIdentity() {
        domain.apply(20L, 10L, "拼团失败");
        verifyNoInteractions(orders);
        verify(repository).save(any());
    }
}
