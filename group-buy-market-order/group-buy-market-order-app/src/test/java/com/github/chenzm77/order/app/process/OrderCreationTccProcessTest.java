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
import com.github.chenzm77.order.app.strategy.OrderCreationStrategy;
import com.github.chenzm77.order.app.acl.GroupBuyProvider;
import com.github.chenzm77.order.app.acl.InventoryProvider;
import com.github.chenzm77.order.app.acl.UserAddressProvider;
import com.github.chenzm77.order.domain.order.model.valueobject.ShippingAddress;
import com.github.chenzm77.order.app.acl.MarketingProvider;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.order.model.valueobject.PriceQuote;
import com.github.chenzm77.order.domain.order.model.valueobject.PriceQuoteItem;
import com.github.chenzm77.order.domain.order.service.OrderDomainService;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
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

    @Mock private UserAddressProvider userAddressProvider;
    private final ShippingAddress address =
            new ShippingAddress("name", "13800000000", "p", "c", "d", "street");

    private OrderCreationTccProcess process;
    private PriceQuote quote;

    @BeforeEach
    void setUp() throws Exception {
        process = new OrderCreationTccProcess();
        inject("processRepository", processRepository);
        inject("txSupport", txSupport);
        inject("pricingPolicy", pricingPolicy);
        inject("userAddressProvider", userAddressProvider);
        lenient().when(userAddressProvider.getShippingAddressAsync(anyLong(), anyLong()))
                .thenReturn(CompletableFuture.completedFuture(address));
        inject("inventoryProvider", inventoryProvider);
        inject("marketingProvider", marketingProvider);
        inject("orderDomainService", orderDomainService);
        inject("strategies", Collections.singletonList(new NormalOrderCreationStrategy()));
        inject("leaseSeconds", 30L);
        inject("decisionTimeoutSeconds", 300L);

        quote = quote(null, 0L);
        when(processRepository.findByRequestId(anyString())).thenReturn(null);
        lenient().when(pricingPolicy.quote(any(NormalizedOrderRequest.class), eq(7L)))
                .thenAnswer(invocation -> quote);
        lenient().when(processRepository.renewLease(anyLong(), anyString(), anyLong(), anyLong())).thenReturn(1);
        lenient().when(processRepository.markProgress(anyLong(), anyString(), anyLong(), nullable(String.class)))
                .thenReturn(1);
        lenient().when(txSupport.getOrCreate(any(), anyString(), any(), eq(address), anyString(), anyLong(), anyLong()))
                .thenAnswer(invocation -> state(invocation.getArgument(4), invocation.getArgument(6), invocation.getArgument(1), quote,
                        invocation.getArgument(0)));
        lenient().when(inventoryProvider.tryReserveOrderInventoryAsync(anyLong(), anyLong(), isNull(), anyList()))
                .thenReturn(CompletableFuture.completedFuture(inventoryReserved()));
    }

    @Test
    void happyPath_commitsOnlyAfterValidatedTryResult() {
        CreateOrderResponseDTO response = process.createOrder(normalRequest(null), 7L);

        assertEquals(Long.valueOf(9001L), response.getOrderId());
        assertEquals(Constants.OrderStatus.CREATED, response.getStatus());
        verify(txSupport).commitOrder(eq(9001L), anyString(),
                argThat(order -> address.equals(order.getShippingAddress())),
                anyList(), isNull(), isNull(), anyLong());
        verifyNoInteractions(marketingProvider);
        verify(txSupport, never()).abortByOwner(anyLong(), anyString(), anyString(), anyString(),
                anyString(), any(), any(), anyLong());
    }

    @Test
    void usesStoredAddressIfConcurrentCreationAlreadyFrozeIt() {
        var previousAddress = new ShippingAddress("first recipient", "13800000000", "p", "c", "d", "old street");
        when(txSupport.getOrCreate(any(), anyString(), any(), eq(address), anyString(), anyLong(), anyLong()))
                .thenAnswer(invocation -> {
                    var existing = state(invocation.getArgument(4), invocation.getArgument(6), invocation.getArgument(1), quote, invocation.getArgument(0));
                    existing.setAddressSnapshotJson(JSON.toJSONString(previousAddress));
                    return existing;
                });

        process.createOrder(normalRequest(null), 7L);

        verify(txSupport).commitOrder(eq(9001L), anyString(),
                argThat(order -> previousAddress.equals(order.getShippingAddress())),
                anyList(), isNull(), isNull(), anyLong());
    }

    @Test
    void joiningAnAlmostExpiredTeamUsesItsDeadline() throws Exception {
        OrderCreationStrategy strategy = groupStrategy();
        var request = groupRequest(null);
        long expireTime = Instant.now().getEpochSecond() + 30;
        when(inventoryProvider.tryReserveOrderInventoryAsync(eq(9001L), eq(100L), eq(301L), anyList()))
                .thenReturn(CompletableFuture.completedFuture(inventoryReserved()));
        when(strategy.tryReserveGroupAsync(eq(9001L), any(), any()))
                .thenReturn(CompletableFuture.completedFuture(groupReserved(expireTime)));

        assertEquals(expireTime * 1000, process.createOrder(request, 7L).getPaymentDeadlineAt());
        verify(txSupport).commitOrder(eq(9001L), anyString(),
                argThat(order -> order.getPaymentDeadlineAt() == expireTime * 1000),
                anyList(), eq(400L), eq(500L), anyLong());
    }

    @Test
    void startsAllThreeTriesBeforeWaitingAndCommitsOnlyAfterLastResult() throws Exception {
        var strategy = groupStrategy();
        quote = quote(55L, 200L);
        var inventory = new CompletableFuture<InventoryProvider.InventoryTryResult>();
        var coupon = new CompletableFuture<MarketingProvider.CouponTryResult>();
        var group = new CompletableFuture<GroupBuyProvider.GroupTryResult>();
        var allStarted = new CountDownLatch(3);
        when(inventoryProvider.tryReserveOrderInventoryAsync(eq(9001L), eq(100L), eq(301L), anyList()))
                .thenAnswer(invocation -> {
                    allStarted.countDown();
                    return inventory;
                });
        when(marketingProvider.tryReserveOrderCouponAsync(eq(9001L), eq(7L), eq(55L), eq(100L),
                eq(1000L), eq(200L))).thenAnswer(invocation -> {
                    allStarted.countDown();
                    return coupon;
                });
        when(strategy.tryReserveGroupAsync(eq(9001L), any(), any())).thenAnswer(invocation -> {
            allStarted.countDown();
            return group;
        });

        var worker = Executors.newSingleThreadExecutor();
        try {
            var response = worker.submit(() -> process.createOrder(groupRequest(55L), 7L));
            assertTrue(allStarted.await(3, TimeUnit.SECONDS));
            inventory.complete(inventoryReserved());
            coupon.complete(MarketingProvider.CouponTryResult.builder()
                    .orderId(9001L).userCouponId(55L).discountAmount(200L).status("RESERVED").build());
            assertFalse(response.isDone());
            verify(txSupport, never()).commitOrder(anyLong(), anyString(), any(), anyList(), any(), any(), anyLong());
            group.complete(groupReserved(Instant.now().getEpochSecond() + 300));

            assertEquals(9001L, response.get(3, TimeUnit.SECONDS).getOrderId());
            verify(txSupport).commitOrder(eq(9001L), anyString(), any(), anyList(), eq(400L), eq(500L), anyLong());
        } finally {
            inventory.cancel(false);
            coupon.cancel(false);
            group.cancel(false);
            worker.shutdownNow();
        }
    }

    @Test
    void businessRejectionWinsOverAnotherBranchTimeout() {
        quote = quote(55L, 200L);
        var soldOut = new AppException("1002", "sold out", ErrorCategory.CONFLICT);
        when(inventoryProvider.tryReserveOrderInventoryAsync(anyLong(), anyLong(), isNull(), anyList()))
                .thenReturn(CompletableFuture.failedFuture(new CompletionException(soldOut)));
        when(marketingProvider.tryReserveOrderCouponAsync(eq(9001L), eq(7L), eq(55L), eq(100L),
                eq(1000L), eq(200L))).thenReturn(CompletableFuture.failedFuture(new TimeoutException()));

        assertSame(soldOut, assertThrows(AppException.class, () -> process.createOrder(normalRequest(55L), 7L)));
        verify(txSupport).abortByOwner(eq(9001L), anyString(), eq("1002"), eq("sold out"),
                eq(Constants.OrderType.NORMAL), eq(55L), isNull(), anyLong());
        verify(txSupport, never()).commitOrder(anyLong(), anyString(), any(), anyList(), any(), any(), anyLong());
    }

    @Test
    void anotherBranchStillStartsAfterSynchronousFailure() {
        quote = quote(55L, 200L);
        var routingFailure = new IllegalStateException("inventory reference unavailable");
        var couponRejected = new AppException("7006", "coupon expired", ErrorCategory.CONFLICT);
        when(inventoryProvider.tryReserveOrderInventoryAsync(anyLong(), anyLong(), isNull(), anyList()))
                .thenThrow(routingFailure);
        when(marketingProvider.tryReserveOrderCouponAsync(eq(9001L), eq(7L), eq(55L), eq(100L),
                eq(1000L), eq(200L))).thenReturn(CompletableFuture.failedFuture(couponRejected));

        assertSame(couponRejected, assertThrows(AppException.class,
                () -> process.createOrder(normalRequest(55L), 7L)));
        verify(txSupport).abortByOwner(eq(9001L), anyString(), eq("7006"), eq("coupon expired"),
                eq(Constants.OrderType.NORMAL), eq(55L), isNull(), anyLong());
    }

    @Test
    void lostLeaseWhileWaitingCannotAbortEvenWithDefiniteRejection() {
        when(processRepository.renewLease(anyLong(), anyString(), anyLong(), anyLong())).thenReturn(0);
        when(inventoryProvider.tryReserveOrderInventoryAsync(anyLong(), anyLong(), isNull(), anyList()))
                .thenReturn(CompletableFuture.failedFuture(new AppException("1002", "sold out", ErrorCategory.CONFLICT)));

        AppException error = assertThrows(AppException.class, () -> process.createOrder(normalRequest(null), 7L));

        assertEquals(ResponseCode.ORDER_CREATION_LEASE_LOST.getCode(), error.getCode());
        verify(txSupport, never()).abortByOwner(anyLong(), anyString(), anyString(), anyString(),
                anyString(), any(), any(), anyLong());
        verify(txSupport, never()).commitOrder(anyLong(), anyString(), any(), anyList(), any(), any(), anyLong());
    }

    @Test
    void inventoryBusinessRejection_abortsAndPublishesCancelDecision() {
        when(inventoryProvider.tryReserveOrderInventoryAsync(anyLong(), anyLong(), isNull(), anyList()))
                .thenReturn(CompletableFuture.failedFuture(new AppException(
                        "1002",
                        "sold out",
                        ErrorCategory.CONFLICT)));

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
        when(inventoryProvider.tryReserveOrderInventoryAsync(anyLong(), anyLong(), isNull(), anyList()))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("timeout after remote commit")));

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
        when(inventoryProvider.tryReserveOrderInventoryAsync(anyLong(), anyLong(), isNull(), anyList()))
                .thenReturn(CompletableFuture.completedFuture(InventoryProvider.InventoryTryResult.builder()
                        .orderId(9999L).status("RESERVED").build()));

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
        when(marketingProvider.tryReserveOrderCouponAsync(eq(9001L), eq(7L), eq(55L), eq(100L),
                eq(1000L), eq(200L))).thenReturn(CompletableFuture.completedFuture(MarketingProvider.CouponTryResult.builder()
                .orderId(9001L).userCouponId(55L).discountAmount(199L).status("RESERVED").build()));

        AppException error = assertThrows(AppException.class,
                () -> process.createOrder(normalRequest(55L), 7L));

        assertEquals(ResponseCode.SYSTEM_ERROR.getCode(), error.getCode());
        verify(txSupport, never()).commitOrder(anyLong(), anyString(), any(), anyList(), any(), any(), anyLong());
    }

    @Test
    void lostLease_stopsBeforeCallingParticipant() throws Exception {
        inject("leaseSeconds", 90L); // 流程仅剩 30 秒租期，需要在 Try 前续租。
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
        when(inventoryProvider.tryReserveOrderInventoryAsync(anyLong(), anyLong(), isNull(), anyList()))
                .thenReturn(CompletableFuture.failedFuture(original));
        org.junit.jupiter.api.Assertions.assertSame(original, assertThrows(AppException.class,
                () -> process.createOrder(normalRequest(null), 7L)));
        verify(txSupport, never()).abortByOwner(anyLong(), anyString(), anyString(), anyString(),
                anyString(), any(), any(), anyLong());
    }

    @Test
    void unknownBusinessCode_isNotGuessedToBeTerminal() {
        AppException original = new AppException("NEW_CODE", "unknown", ErrorCategory.CONFLICT);
        when(inventoryProvider.tryReserveOrderInventoryAsync(anyLong(), anyLong(), isNull(), anyList()))
                .thenReturn(CompletableFuture.failedFuture(original));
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

    private OrderCreationStrategy groupStrategy() throws Exception {
        OrderCreationStrategy strategy = mock(OrderCreationStrategy.class);
        when(strategy.orderType()).thenReturn(Constants.OrderType.GROUP_BUY);
        inject("strategies", List.of(strategy));
        return strategy;
    }

    private CreateOrderCommandDTO groupRequest(Long couponId) {
        var request = normalRequest(couponId);
        request.setOrderType(Constants.OrderType.GROUP_BUY);
        request.setActivityId(301L);
        request.setGroupAction(Constants.GroupAction.JOIN_TEAM);
        request.setTeamId(400L);
        return request;
    }

    private InventoryProvider.InventoryTryResult inventoryReserved() {
        return InventoryProvider.InventoryTryResult.builder().orderId(9001L).status("RESERVED").build();
    }

    private GroupBuyProvider.GroupTryResult groupReserved(long expireTime) {
        return GroupBuyProvider.GroupTryResult.builder()
                .orderId(9001L).teamId(400L).teamMemberId(500L).teamExpireTime(expireTime).status("TRIED").build();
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

    private OrderCreationProcessState state(String ownerToken, Long deadline, String fingerprint, PriceQuote frozen,
                                            NormalizedOrderRequest request) {
        long now = Instant.now().getEpochSecond();
        return OrderCreationProcessState.builder()
                .orderId(9001L).requestId("request-1").userId(7L).requestFingerprint(fingerprint)
                .orderType(request.getOrderType()).userCouponId(frozen.getUserCouponId())
                .priceSnapshotJson(JSON.toJSONString(frozen)).addressSnapshotJson(JSON.toJSONString(address))
                .status(OrderCreationProcessState.TRYING).ownerToken(ownerToken)
                .leaseUntil(now + 30).decisionDeadline(deadline)
                .lastProgressAt(now).version(0L).build();
    }

    private void inject(String fieldName, Object value) throws Exception {
        java.lang.reflect.Field field = OrderCreationTccProcess.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(process, value);
    }

    @Test
    void concurrentWinnerMustMatchEvenWhenAlreadyCommitted() {
        when(txSupport.getOrCreate(any(), anyString(), any(), eq(address), anyString(), anyLong(), anyLong()))
                .thenReturn(OrderCreationProcessState.builder().userId(8L).requestFingerprint("other")
                        .status(OrderCreationProcessState.COMMITTED).build());
        var error = assertThrows(AppException.class, () -> process.createOrder(normalRequest(null), 7L));
        assertEquals(ResponseCode.IDEMPOTENCY_CONFLICT.getCode(), error.getCode());
        verifyNoInteractions(inventoryProvider, marketingProvider);
    }
}
