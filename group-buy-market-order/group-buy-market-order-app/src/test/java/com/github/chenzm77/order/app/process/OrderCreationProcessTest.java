package com.github.chenzm77.order.app.process;

import com.github.chenzm77.order.api.dto.CreateOrderCommandDTO;
import com.github.chenzm77.order.api.dto.CreateOrderResponseDTO;
import com.github.chenzm77.order.app.pricing.OrderPricingPolicy;
import com.github.chenzm77.order.app.strategy.OrderCreationStrategy;
import com.github.chenzm77.order.domain.acl.InventoryProvider;
import com.github.chenzm77.order.domain.acl.MarketingProvider;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.order.repository.OrderRepository;
import com.github.chenzm77.order.domain.pricing.PriceQuote;
import com.github.chenzm77.order.app.process.model.OrderCreationSaga;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.exception.AppException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Field;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderCreationProcessTest {

    @Mock private OrderCreationTransactions transactions;
    @Mock private OrderRepository orderRepository;
    @Mock private OrderPricingPolicy pricingPolicy;
    @Mock private InventoryProvider inventoryProvider;
    @Mock private MarketingProvider marketingProvider;
    @Mock private OrderCreationStrategy strategy;

    private OrderCreationProcess process;

    @BeforeEach
    void setUp() throws Exception {
        process = new OrderCreationProcess();
        inject("transactions", transactions);
        inject("orderRepository", orderRepository);
        inject("pricingPolicy", pricingPolicy);
        inject("inventoryProvider", inventoryProvider);
        inject("marketingProvider", marketingProvider);
        inject("strategies", Collections.singletonList(strategy));
    }

    @Test
    void coordinatorNeverOwnsADatabaseTransaction() throws Exception {
        assertFalse(OrderCreationProcess.class.isAnnotationPresent(Transactional.class));
        assertFalse(OrderCreationProcess.class
                .getMethod("createOrder", CreateOrderCommandDTO.class, Long.class)
                .isAnnotationPresent(Transactional.class));
    }

    @Test
    void normalOrderPersistsEveryCheckpointAroundRemoteCalls() {
        when(strategy.orderType()).thenReturn(Constants.OrderType.NORMAL);
        CreateOrderCommandDTO request = normalRequest();
        OrderCreationSaga saga = stubNewSaga(request, Constants.OrderType.NORMAL, null);
        PriceQuote quote = quote(2000L, null);
        when(pricingPolicy.quote(request, 1L)).thenReturn(quote);
        when(inventoryProvider.reserveInventory("request-1", 20L, null, 2)).thenReturn(91L);
        doAnswer(invocation -> {
            saga.setOrderInventoryId(91L);
            saga.completeForwardStep(Constants.OrderCreationStep.INVENTORY_RESERVED);
            return saga;
        }).when(transactions).checkpoint(eq("request-1"),
                eq(Constants.OrderCreationStep.INVENTORY_RESERVED), any());

        Order order = Order.createCreating("request-1", 1L, Constants.OrderType.NORMAL,
                10L, 20L, null, null, null, 2, 2000L, 30L);
        order.applyPrice(quote);
        order.setId(100L);
        doAnswer(invocation -> {
            saga.setOrderId(100L);
            saga.completeForwardStep(Constants.OrderCreationStep.ORDER_CREATED);
            return order;
        }).when(transactions).createOrderAndCheckpoint(eq("request-1"), any(Order.class));
        when(transactions.find("request-1")).thenReturn(saga);
        doAnswer(invocation -> {
            saga.completeForwardStep(Constants.OrderCreationStep.RESOURCES_BINDING);
            return saga;
        }).when(transactions).checkpoint(eq("request-1"),
                eq(Constants.OrderCreationStep.RESOURCES_BINDING), any());
        order.setStatus(Constants.OrderStatus.CREATED);
        when(transactions.completeCreation("request-1")).thenReturn(order);

        CreateOrderResponseDTO response = process.createOrder(request, 1L);

        assertEquals(Long.valueOf(100L), response.getOrderId());
        verify(inventoryProvider).reserveInventory("request-1", 20L, null, 2);
        verify(transactions).checkpoint(eq("request-1"),
                eq(Constants.OrderCreationStep.INVENTORY_RESERVED), any());
        verify(inventoryProvider).bindOrderInventory("request-1", 100L);
        verify(transactions).checkpoint(eq("request-1"),
                eq(Constants.OrderCreationStep.RESOURCES_BINDING), any());
        verify(transactions).completeCreation("request-1");
    }

    @Test
    void compensationUsesRequestIntentEvenWhenNoRemoteIdsWereCheckpointed() {
        CreateOrderCommandDTO request = normalRequest();
        request.setOrderType(Constants.OrderType.GROUP_BUY);
        request.setActivityId(40L);
        request.setGroupAction(Constants.GroupAction.OPEN_TEAM);
        request.setUserCouponId(50L);
        when(strategy.orderType()).thenReturn(Constants.OrderType.GROUP_BUY);
        OrderCreationSaga saga = stubNewSaga(request, Constants.OrderType.GROUP_BUY, 50L);
        doThrow(new AppException("PRICE_FAILURE", "pricing failed"))
                .when(pricingPolicy).quote(request, 1L);
        doAnswer(invocation -> {
            saga.beginCompensation(invocation.getArgument(1));
            return saga;
        }).when(transactions).beginCompensation(eq("request-1"), anyString());

        assertThrows(AppException.class, () -> process.createOrder(request, 1L));

        verify(strategy).compensateGroup("request-1", "ORDER_CREATION_SAGA");
        verify(inventoryProvider).cancelInventoryReservation("request-1", "ORDER_CREATION_SAGA");
        verify(marketingProvider).releaseCouponReservation("request-1", "ORDER_CREATION_SAGA");
        verify(transactions).completeCompensation("request-1");
    }

    private OrderCreationSaga stubNewSaga(CreateOrderCommandDTO request,
                                          String orderType, Long couponId) {
        OrderCreationSaga saga = OrderCreationSaga.start(
                request.getRequestId(), 1L, orderType, couponId, "pending");
        when(transactions.getOrCreate(
                eq(request.getRequestId()), eq(1L), eq(orderType), eq(couponId), anyString()))
                .thenAnswer(invocation -> {
                    saga.setRequestFingerprint(invocation.getArgument(4));
                    return saga;
                });
        return saga;
    }

    private CreateOrderCommandDTO normalRequest() {
        return CreateOrderCommandDTO.builder()
                .requestId("request-1")
                .spuId(10L)
                .skuId(20L)
                .quantity(2)
                .expectedPayableAmount(2000L)
                .addressId(30L)
                .orderType(Constants.OrderType.NORMAL)
                .build();
    }

    private PriceQuote quote(Long payableAmount, Integer groupSize) {
        return PriceQuote.builder()
                .spuId(10L).skuId(20L).quantity(2)
                .originalUnitPrice(1000L).dealUnitPrice(1000L)
                .goodsOriginalAmount(2000L).activityDiscountAmount(0L)
                .couponDiscountAmount(0L).payableAmount(payableAmount)
                .priceRuleVersion("test").groupSize(groupSize)
                .build();
    }

    private void inject(String name, Object value) throws Exception {
        Field field = OrderCreationProcess.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(process, value);
    }
}
