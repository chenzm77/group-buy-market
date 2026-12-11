package com.github.chenzm77.marketing.app.service;

import com.github.chenzm77.marketing.app.acl.OrderCreationDecisionProvider;
import com.github.chenzm77.marketing.domain.ordercoupon.model.aggregate.OrderCoupon;
import com.github.chenzm77.marketing.domain.ordercoupon.repository.OrderCouponRepository;
import java.util.List;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;

class OrderCouponReconciliationServiceTest {
    @Test
    void unresolvedFirstPageDoesNotHideLaterOrdersAndIsRevisitedNextPass() {
        var repository = mock(OrderCouponRepository.class);
        var decisions = mock(OrderCreationDecisionProvider.class);
        var orders = mock(OrderCouponApplicationService.class);
        var reconciler = new OrderCouponReconciliationService(repository, decisions, orders);
        var firstPage = LongStream.rangeClosed(1, 100)
                .mapToObj(id -> OrderCoupon.builder().orderId(id).createTime(1L).build()).toList();
        var later = OrderCoupon.builder().orderId(101L).createTime(1L).build();
        when(repository.findReservedBefore(anyLong(), isNull(), isNull(), eq(100))).thenReturn(firstPage);
        when(repository.findReservedBefore(anyLong(), eq(1L), eq(100L), eq(100))).thenReturn(List.of(later));
        when(decisions.query(anyLong())).thenReturn(new OrderCreationDecisionProvider.OrderCreationDecision(true, "TRYING"));
        when(decisions.query(101L)).thenReturn(new OrderCreationDecisionProvider.OrderCreationDecision(true, "COMMITTED"));

        reconciler.reconcile();
        reconciler.reconcile();
        reconciler.reconcile();

        verify(orders).confirmOrderCreation(101L);
        verify(decisions, times(2)).query(1L);
    }
}
