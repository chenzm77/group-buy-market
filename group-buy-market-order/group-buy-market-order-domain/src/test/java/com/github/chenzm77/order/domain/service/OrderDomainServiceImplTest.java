package com.github.chenzm77.order.domain.service;

import com.github.chenzm77.order.domain.order.model.valueobject.OrderStateTransition;

import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.order.repository.OrderRepository;
import com.github.chenzm77.order.domain.service.impl.OrderDomainServiceImpl;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.common.exception.AppException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collection;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * O3 状态幂等单测：每个状态方法的三类结果（changed / no-op / 抛异常重试）。
 * 覆盖 8.2：支付重复只一次、成团先于支付抛重试、履约/退款乱序不倒退、取消幂等。
 */
@ExtendWith(MockitoExtension.class)
class OrderDomainServiceImplTest {

    @Mock private OrderRepository orderRepository;
    private OrderDomainServiceImpl service;

    @BeforeEach
    void setUp() throws Exception {
        service = new OrderDomainServiceImpl();
        inject(service, "orderRepository", orderRepository);
    }

    private void inject(Object target, String fieldName, Object value) throws Exception {
        java.lang.reflect.Field f = OrderDomainServiceImpl.class.getDeclaredField(fieldName);
        f.setAccessible(true);
        f.set(target, value);
    }

    private Order order(Long id, String orderType, String status) {
        Order o = Order.create("req-" + id, 1L, orderType, 100L, 200L, null, null, null, 1, 1000L, 1L);
        o.setId(id);
        o.setStatus(status);
        return o;
    }

    @Test
    void getUserOrder_ownerCanReadAndOtherUsersAreForbidden() {
        Order owned = order(1L, Constants.OrderType.NORMAL, Constants.OrderStatus.CREATED);
        when(orderRepository.findById(1L)).thenReturn(owned);
        assertSame(owned, service.getUserOrder(1L, 1L));
        AppException denied = assertThrows(AppException.class, () -> service.getUserOrder(1L, 2L));
        assertEquals(com.github.chenzm77.common.enums.ErrorCategory.FORBIDDEN, denied.getCategory());
        assertEquals("1003", denied.getCode());
        assertThrows(AppException.class, () -> service.getUserOrder(1L, null));
        // 内部 TCC/状态推进查询仍可读，不受用户身份规则污染。
        assertSame(owned, service.getOrder(1L));
    }

    // ===== 支付成功 =====

    @Test
    void handlePaymentSuccess_firstChange_returnsChanged() {
        Order created = order(1L, Constants.OrderType.NORMAL, Constants.OrderStatus.CREATED);
        Order waitShip = order(1L, Constants.OrderType.NORMAL, Constants.OrderStatus.WAIT_SHIP);
        when(orderRepository.findById(1L)).thenReturn(created, waitShip);
        when(orderRepository.casUpdateStatus(1L, Constants.OrderStatus.CREATED, Constants.OrderStatus.WAIT_SHIP))
                .thenReturn(1);

        OrderStateTransition r = service.handlePaymentSuccess(1L);

        assertTrue(r.isChanged());
        assertEquals(Constants.OrderStatus.WAIT_SHIP, r.getOrder().getStatus());
    }

    @Test
    void handlePaymentSuccess_duplicate_isNoOp() {
        Order waitShip = order(1L, Constants.OrderType.NORMAL, Constants.OrderStatus.WAIT_SHIP);
        when(orderRepository.findById(1L)).thenReturn(waitShip);

        OrderStateTransition r = service.handlePaymentSuccess(1L);

        assertFalse(r.isChanged());
        verify(orderRepository, never()).casUpdateStatus(anyLong(), anyString(), anyString());
    }

    @Test
    void handlePaymentSuccess_cancelledOrder_throws() {
        Order cancelled = order(1L, Constants.OrderType.NORMAL, Constants.OrderStatus.CANCELLED);
        when(orderRepository.findById(1L)).thenReturn(cancelled);

        assertThrows(AppException.class, () -> service.handlePaymentSuccess(1L));
    }

    @Test
    void handlePaymentSuccess_casConcurrentLost_reReadNoOp() {
        Order created = order(1L, Constants.OrderType.NORMAL, Constants.OrderStatus.CREATED);
        Order waitShip = order(1L, Constants.OrderType.NORMAL, Constants.OrderStatus.WAIT_SHIP);
        when(orderRepository.findById(1L)).thenReturn(created, waitShip);
        when(orderRepository.casUpdateStatus(1L, Constants.OrderStatus.CREATED, Constants.OrderStatus.WAIT_SHIP))
                .thenReturn(0);

        OrderStateTransition r = service.handlePaymentSuccess(1L);

        assertFalse(r.isChanged());
    }

    // ===== 成团成功 =====

    @Test
    void handleGroupSuccess_beforePayment_throwsRetry() {
        Order created = order(1L, Constants.OrderType.GROUP_BUY, Constants.OrderStatus.CREATED);
        when(orderRepository.findById(1L)).thenReturn(created);

        assertThrows(AppException.class, () -> service.handleGroupSuccessForOrder(1L));
    }

    @Test
    void handleGroupSuccess_firstChange_returnsChanged() {
        Order waitGroup = order(1L, Constants.OrderType.GROUP_BUY, Constants.OrderStatus.WAIT_GROUP);
        Order waitShip = order(1L, Constants.OrderType.GROUP_BUY, Constants.OrderStatus.WAIT_SHIP);
        when(orderRepository.findById(1L)).thenReturn(waitGroup, waitShip);
        when(orderRepository.casUpdateStatus(1L, Constants.OrderStatus.WAIT_GROUP, Constants.OrderStatus.WAIT_SHIP))
                .thenReturn(1);

        OrderStateTransition r = service.handleGroupSuccessForOrder(1L);

        assertTrue(r.isChanged());
    }

    @Test
    void handleGroupSuccess_duplicate_isNoOp() {
        Order waitShip = order(1L, Constants.OrderType.GROUP_BUY, Constants.OrderStatus.WAIT_SHIP);
        when(orderRepository.findById(1L)).thenReturn(waitShip);

        assertFalse(service.handleGroupSuccessForOrder(1L).isChanged());
    }

    // ===== 履约乱序：到货先于发货 =====

    @Test
    void markArrived_fromWaitShip_orShipped_advances() {
        Order waitShip = order(1L, Constants.OrderType.NORMAL, Constants.OrderStatus.WAIT_SHIP);
        Order arrived = order(1L, Constants.OrderType.NORMAL, Constants.OrderStatus.ARRIVED);
        when(orderRepository.findById(1L)).thenReturn(waitShip, arrived);
        when(orderRepository.casUpdateStatusIn(eq(1L), anyCollection(), eq(Constants.OrderStatus.ARRIVED)))
                .thenReturn(1);

        assertTrue(service.markArrived(1L).isChanged());
    }

    @Test
    void markArrived_thenLateShipped_doesNotRegress() {
        Order arrived = order(1L, Constants.OrderType.NORMAL, Constants.OrderStatus.ARRIVED);
        when(orderRepository.findById(1L)).thenReturn(arrived);

        // 已 ARRIVED：后到的 Shipped 不倒退（no-op）
        OrderStateTransition r = service.markShipped(1L);
        assertFalse(r.isChanged());
        assertEquals(Constants.OrderStatus.ARRIVED, r.getOrder().getStatus());
    }

    // ===== 退款乱序：Succeeded 先于 Applied/Approved =====

    @Test
    void markRefunded_fromReceivingState_advances() {
        Order refunding = order(1L, Constants.OrderType.NORMAL, Constants.OrderStatus.REFUNDING);
        Order refunded = order(1L, Constants.OrderType.NORMAL, Constants.OrderStatus.REFUNDED);
        when(orderRepository.findById(1L)).thenReturn(refunding, refunded);
        when(orderRepository.casUpdateStatusIn(eq(1L), anyCollection(), eq(Constants.OrderStatus.REFUNDED)))
                .thenReturn(1);

        assertTrue(service.markRefunded(1L).isChanged());
    }

    @Test
    void markRefunded_thenLateApplied_doesNotRegress() {
        Order refunded = order(1L, Constants.OrderType.NORMAL, Constants.OrderStatus.REFUNDED);
        when(orderRepository.findById(1L)).thenReturn(refunded);

        OrderStateTransition r = service.markRefundApplying(1L);
        assertFalse(r.isChanged());
        assertEquals(Constants.OrderStatus.REFUNDED, r.getOrder().getStatus());
    }

    @Test
    void markRefunded_duplicate_isNoOp() {
        Order refunded = order(1L, Constants.OrderType.NORMAL, Constants.OrderStatus.REFUNDED);
        when(orderRepository.findById(1L)).thenReturn(refunded);

        assertFalse(service.markRefunded(1L).isChanged());
        verify(orderRepository, never()).casUpdateStatusIn(anyLong(), anyCollection(), anyString());
    }

    // ===== 取消/超时幂等 =====

    @Test
    void handleTeamTimeout_created_cancelsChanged() {
        Order created = order(1L, Constants.OrderType.NORMAL, Constants.OrderStatus.CREATED);
        Order cancelled = order(1L, Constants.OrderType.NORMAL, Constants.OrderStatus.CANCELLED);
        when(orderRepository.findById(1L)).thenReturn(created, cancelled);
        when(orderRepository.casUpdateStatus(1L, Constants.OrderStatus.CREATED, Constants.OrderStatus.CANCELLED))
                .thenReturn(1);

        OrderStateTransition r = service.handleTeamTimeout(1L);

        assertTrue(r.isChanged());
        assertEquals(Constants.OrderStatus.CANCELLED, r.getOrder().getStatus());
    }

    @Test
    void handleTeamTimeout_alreadyCancelled_isNoOp() {
        Order cancelled = order(1L, Constants.OrderType.NORMAL, Constants.OrderStatus.CANCELLED);
        when(orderRepository.findById(1L)).thenReturn(cancelled);

        assertFalse(service.handleTeamTimeout(1L).isChanged());
        verify(orderRepository, never()).casUpdateStatus(anyLong(), anyString(), anyString());
    }

    @Test
    void handleTeamTimeout_waitGroup_refundsChanged() {
        Order waitGroup = order(1L, Constants.OrderType.GROUP_BUY, Constants.OrderStatus.WAIT_GROUP);
        Order refunding = order(1L, Constants.OrderType.GROUP_BUY, Constants.OrderStatus.REFUNDING);
        when(orderRepository.findById(1L)).thenReturn(waitGroup, refunding);
        when(orderRepository.casUpdateStatus(1L, Constants.OrderStatus.WAIT_GROUP, Constants.OrderStatus.REFUNDING))
                .thenReturn(1);

        OrderStateTransition r = service.handleTeamTimeout(1L);

        assertTrue(r.isChanged());
        assertEquals(Constants.OrderStatus.REFUNDING, r.getOrder().getStatus());
    }
}
