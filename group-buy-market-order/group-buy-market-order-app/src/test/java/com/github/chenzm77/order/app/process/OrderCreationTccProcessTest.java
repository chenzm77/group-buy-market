package com.github.chenzm77.order.app.process;

import com.alibaba.fastjson.JSON;
import com.github.chenzm77.order.api.dto.CreateOrderCommandDTO;
import com.github.chenzm77.order.api.dto.CreateOrderItemDTO;
import com.github.chenzm77.order.api.dto.CreateOrderResponseDTO;
import com.github.chenzm77.order.app.port.OrderCreationProcessRepository;
import com.github.chenzm77.order.app.pricing.OrderPricingPolicy;
import com.github.chenzm77.order.app.process.model.NormalizedOrderRequest;
import com.github.chenzm77.order.app.process.model.OrderCreationProcessState;
import com.github.chenzm77.order.app.strategy.NormalOrderCreationStrategy;
import com.github.chenzm77.order.app.acl.InventoryProvider;
import com.github.chenzm77.order.app.acl.MarketingProvider;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.order.model.entity.OrderItem;
import com.github.chenzm77.order.domain.order.model.valueobject.PriceQuote;
import com.github.chenzm77.order.domain.order.model.valueobject.PriceQuoteItem;
import com.github.chenzm77.order.domain.service.OrderDomainService;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.common.enums.ErrorCategory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 创建编排器的故障分支测试：明确业务失败才 Abort，技术不确定绝不误提交/误取消。 */
@ExtendWith(MockitoExtension.class)
class OrderCreationTccProcessTest {

    @Mock private OrderCreationProcessRepository processRepository;
    @Mock private OrderCreationTxSupport txSupport;
    @Mock private OrderPricingPolicy pricingPolicy;
    @Mock private InventoryProvider inventoryProvider;
    @Mock private MarketingProvider marketingProvider;
    @Mock private OrderDomainService orderDomainService;

    private OrderCreationTccProcess process;
    private PriceQuote quote;

    @BeforeEach
    void setUp() throws Exception {
        process = new OrderCreationTccProcess();
        inject("processRepository", processRepository);
        inject("txSupport", txSupport);
        inject("pricingPolicy", pricingPolicy);
        inject("inventoryProvider", inventoryProvider);
        inject("marketingProvider", marketingProvider);
        inject("orderDomainService", orderDomainService);
        inject("strategies", Collections.singletonList(new NormalOrderCreationStrategy()));
        inject("leaseSeconds", 30L);
        inject("decisionTimeoutSeconds", 300L);

        quote = quote(null, 0L);
        when(processRepository.findByRequestId(anyString())).thenReturn(null);
        lenient().when(pricingPolicy.quote(any(NormalizedOrderRequest.class), eq(7L))).thenReturn(quote);
        lenient().when(processRepository.renewLease(anyLong(), anyString(), anyLong(), anyLong())).thenReturn(1);
        lenient().when(processRepository.markProgress(anyLong(), anyString(), anyLong(), nullable(String.class)))
                .thenReturn(1);
        when(txSupport.getOrCreate(any(), anyString(), any(), anyString(), anyLong(), anyLong()))
                .thenAnswer(invocation -> state(invocation.getArgument(3), invocation.getArgument(5), quote));
        lenient().when(inventoryProvider.tryReserveOrderInventory(anyLong(), anyLong(), isNull(), anyList()))
                .thenReturn(InventoryProvider.InventoryTryResult.builder()
                        .orderId(9001L).status("RESERVED").build());
    }

    @Test
    void happyPath_commitsOnlyAfterValidatedTryResult() {
        CreateOrderResponseDTO response = process.createOrder(normalRequest(null), 7L);

        assertEquals(Long.valueOf(9001L), response.getOrderId());
        assertEquals(Constants.OrderStatus.CREATED, response.getStatus());
        verify(txSupport).commitOrder(eq(9001L), anyString(), any(Order.class),
                anyList(), isNull(), isNull(), anyLong());
        verify(txSupport, never()).abortByOwner(anyLong(), anyString(), anyString(), anyString(),
                anyString(), any(), any(), anyLong());
    }

    @Test
    void inventoryBusinessRejection_abortsAndPublishesCancelDecision() {
        when(inventoryProvider.tryReserveOrderInventory(anyLong(), anyLong(), isNull(), anyList()))
                .thenThrow(new AppException(
                        "1002",
                        "sold out",
                        ErrorCategory.CONFLICT));

        AppException error = assertThrows(AppException.class,
                () -> process.createOrder(normalRequest(null), 7L));

        assertEquals("1002", error.getCode());
        verify(txSupport).abortByOwner(eq(9001L), anyString(),
                eq("1002"), eq("sold out"),
                eq(Constants.OrderType.NORMAL), isNull(), isNull(), anyLong());
        verify(txSupport, never()).commitOrder(anyLong(), anyString(), any(), anyList(), any(), any(), anyLong());
    }

    @Test
    void rpcTimeout_keepsTryingForSafeRetry() {
        when(inventoryProvider.tryReserveOrderInventory(anyLong(), anyLong(), isNull(), anyList()))
                .thenThrow(new RuntimeException("timeout after remote commit"));

        RuntimeException error = assertThrows(RuntimeException.class,
                () -> process.createOrder(normalRequest(null), 7L));

        assertEquals("timeout after remote commit", error.getMessage());
        verify(txSupport, never()).abortByOwner(anyLong(), anyString(), anyString(), anyString(),
                anyString(), any(), any(), anyLong());
        verify(txSupport, never()).commitOrder(anyLong(), anyString(), any(), anyList(), any(), any(), anyLong());
        verify(processRepository).markProgress(eq(9001L), anyString(), anyLong(),
                eq("timeout after remote commit"));
    }

    @Test
    void malformedInventoryResponse_isTechnicalUncertaintyNotSuccess() {
        when(inventoryProvider.tryReserveOrderInventory(anyLong(), anyLong(), isNull(), anyList()))
                .thenReturn(InventoryProvider.InventoryTryResult.builder()
                        .orderId(9999L).status("RESERVED").build());

        AppException error = assertThrows(AppException.class,
                () -> process.createOrder(normalRequest(null), 7L));

        assertEquals(ResponseCode.SYSTEM_ERROR.getCode(), error.getCode());
        verify(txSupport, never()).commitOrder(anyLong(), anyString(), any(), anyList(), any(), any(), anyLong());
        verify(txSupport, never()).abortByOwner(anyLong(), anyString(), anyString(), anyString(),
                anyString(), any(), any(), anyLong());
    }

    @Test
    void couponResponseMustMatchFrozenQuote() {
        quote = quote(55L, 200L);
        when(pricingPolicy.quote(any(NormalizedOrderRequest.class), eq(7L))).thenReturn(quote);
        when(marketingProvider.tryReserveOrderCoupon(eq(9001L), eq(7L), eq(55L), eq(100L),
                eq(1000L), eq(200L))).thenReturn(MarketingProvider.CouponTryResult.builder()
                .orderId(9001L).userCouponId(55L).discountAmount(199L).status("RESERVED").build());

        AppException error = assertThrows(AppException.class,
                () -> process.createOrder(normalRequest(55L), 7L));

        assertEquals(ResponseCode.SYSTEM_ERROR.getCode(), error.getCode());
        verify(txSupport, never()).commitOrder(anyLong(), anyString(), any(), anyList(), any(), any(), anyLong());
    }

    @Test
    void lostLease_stopsBeforeCallingParticipant() {
        when(processRepository.renewLease(anyLong(), anyString(), anyLong(), anyLong())).thenReturn(0);

        AppException error = assertThrows(AppException.class,
                () -> process.createOrder(normalRequest(null), 7L));

        assertEquals(ResponseCode.ORDER_CREATION_LEASE_LOST.getCode(), error.getCode());
        verifyNoInteractions(inventoryProvider);
        verify(txSupport, never()).commitOrder(anyLong(), anyString(), any(), anyList(), any(), any(), anyLong());
    }

    @Test
    void unavailableSharedError_isPropagatedWithoutCancelling() {
        AppException original = new AppException("504", "dependency unavailable", ErrorCategory.UNAVAILABLE);
        when(inventoryProvider.tryReserveOrderInventory(anyLong(), anyLong(), isNull(), anyList()))
                .thenThrow(original);
        org.junit.jupiter.api.Assertions.assertSame(original, assertThrows(AppException.class,
                () -> process.createOrder(normalRequest(null), 7L)));
        verify(txSupport, never()).abortByOwner(anyLong(), anyString(), anyString(), anyString(),
                anyString(), any(), any(), anyLong());
    }

    @Test
    void unknownBusinessCode_isNotGuessedToBeTerminal() {
        AppException original = new AppException("NEW_CODE", "unknown", ErrorCategory.CONFLICT);
        when(inventoryProvider.tryReserveOrderInventory(anyLong(), anyLong(), isNull(), anyList()))
                .thenThrow(original);
        org.junit.jupiter.api.Assertions.assertSame(original, assertThrows(AppException.class,
                () -> process.createOrder(normalRequest(null), 7L)));
        verify(txSupport, never()).abortByOwner(anyLong(), anyString(), anyString(), anyString(),
                anyString(), any(), any(), anyLong());
    }

    @Test
    void commitFailure_doesNotBecomeParticipantRejectionBecauseCodeLooksTheSame() {
        AppException original = new AppException("1002", "local commit failed", ErrorCategory.CONFLICT);
        doThrow(original).when(txSupport).commitOrder(eq(9001L), anyString(), any(Order.class),
                anyList(), isNull(), isNull(), anyLong());
        org.junit.jupiter.api.Assertions.assertSame(original, assertThrows(AppException.class,
                () -> process.createOrder(normalRequest(null), 7L)));
        verify(txSupport, never()).abortByOwner(anyLong(), anyString(), anyString(), anyString(),
                anyString(), any(), any(), anyLong());
    }

    private CreateOrderCommandDTO normalRequest(Long couponId) {
        return CreateOrderCommandDTO.builder()
                .requestId("request-1").spuId(100L).addressId(10L)
                .orderType(Constants.OrderType.NORMAL).userCouponId(couponId)
                .items(Collections.singletonList(
                        CreateOrderItemDTO.builder().skuId(201L).quantity(1).build()))
                .build();
    }

    private PriceQuote quote(Long couponId, Long discount) {
        PriceQuoteItem item = PriceQuoteItem.builder()
                .skuId(201L).quantity(1).originalUnitPrice(1000L).dealUnitPrice(1000L)
                .originalSubtotal(1000L).activityDiscountSubtotal(0L).dealSubtotal(1000L).build();
        return PriceQuote.builder()
                .spuId(100L).orderType(Constants.OrderType.NORMAL)
                .items(Collections.singletonList(item))
                .goodsOriginalAmount(1000L).activityDiscountAmount(0L)
                .userCouponId(couponId).couponDiscountAmount(discount)
                .payableAmount(1000L - discount).priceRuleVersion(Constants.PriceRuleVersion.V1)
                .quotedAt(System.currentTimeMillis()).build();
    }

    private OrderCreationProcessState state(String ownerToken, Long deadline, PriceQuote frozen) {
        long now = Instant.now().getEpochSecond();
        return OrderCreationProcessState.builder()
                .orderId(9001L).requestId("request-1").userId(7L)
                .orderType(Constants.OrderType.NORMAL).userCouponId(frozen.getUserCouponId())
                .priceSnapshotJson(JSON.toJSONString(frozen))
                .status(OrderCreationProcessState.TRYING).ownerToken(ownerToken)
                .leaseUntil(now + 30).decisionDeadline(deadline)
                .lastProgressAt(now).version(0L).build();
    }

    private void inject(String fieldName, Object value) throws Exception {
        java.lang.reflect.Field field = OrderCreationTccProcess.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(process, value);
    }
}
