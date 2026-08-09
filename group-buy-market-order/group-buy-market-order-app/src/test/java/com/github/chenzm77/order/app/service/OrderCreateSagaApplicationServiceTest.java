package com.github.chenzm77.order.app.service;

import com.github.chenzm77.order.api.dto.CreateOrderCommandDTO;
import com.github.chenzm77.order.api.dto.CreateOrderResponseDTO;
import com.github.chenzm77.order.domain.acl.GoodsProvider;
import com.github.chenzm77.order.domain.acl.GroupBuyProvider;
import com.github.chenzm77.order.domain.acl.InventoryProvider;
import com.github.chenzm77.order.domain.acl.MarketingProvider;
import com.github.chenzm77.order.domain.event.DomainEventPublisher;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.order.repository.OrderRepository;
import com.github.chenzm77.order.domain.pricing.PriceChangedException;
import com.github.chenzm77.order.domain.service.saga.model.aggregate.OrderCreateSaga;
import com.github.chenzm77.order.domain.service.saga.repository.OrderCreateSagaRepository;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.exception.AppException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import static org.mockito.Mockito.lenient;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 阶段 1 + 5-A：订单创建 Saga 单测（成功 / 补偿 / 幂等 / 补偿中续跑 / 价格变化不预留 / 零元本地完成） */
@ExtendWith(MockitoExtension.class)
class OrderCreateSagaApplicationServiceTest {

    @Mock private OrderCreateSagaRepository sagaRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private GoodsProvider goodsProvider;
    @Mock private MarketingProvider marketingProvider;
    @Mock private InventoryProvider inventoryProvider;
    @Mock private GroupBuyProvider groupBuyProvider;
    @Mock private DomainEventPublisher domainEventPublisher;
    @Mock private OrderApplicationService orderApplicationService;

    private OrderPricingService pricingService;
    private OrderCreateSagaApplicationService service;

    @BeforeEach
    void setUp() throws Exception {
        pricingService = new OrderPricingService();
        inject(pricingService, OrderPricingService.class, "goodsProvider", goodsProvider);
        inject(pricingService, OrderPricingService.class, "marketingProvider", marketingProvider);

        service = new OrderCreateSagaApplicationService();
        inject(service, OrderCreateSagaApplicationService.class, "sagaRepository", sagaRepository);
        inject(service, OrderCreateSagaApplicationService.class, "orderRepository", orderRepository);
        inject(service, OrderCreateSagaApplicationService.class, "orderPricingService", pricingService);
        inject(service, OrderCreateSagaApplicationService.class, "inventoryProvider", inventoryProvider);
        inject(service, OrderCreateSagaApplicationService.class, "groupBuyProvider", groupBuyProvider);
        inject(service, OrderCreateSagaApplicationService.class, "marketingProvider", marketingProvider);
        inject(service, OrderCreateSagaApplicationService.class, "domainEventPublisher", domainEventPublisher);
        inject(service, OrderCreateSagaApplicationService.class, "orderApplicationService", orderApplicationService);
        // mock save 回填 order.id（模拟 DB 主键）
        lenient().doAnswer(inv -> {
            Order o = inv.getArgument(0);
            if (o.getId() == null) {
                o.setId(1000L);
            }
            return null;
        }).when(orderRepository).save(any(Order.class));
    }

    private void inject(Object target, Class<?> clazz, String fieldName, Object value) throws Exception {
        java.lang.reflect.Field f = clazz.getDeclaredField(fieldName);
        f.setAccessible(true);
        f.set(target, value);
    }

    private CreateOrderCommandDTO normalRequest() {
        return CreateOrderCommandDTO.builder()
                .requestId("req-1").spuId(100L).skuId(200L).activityId(null)
                .quantity(2).expectedPayableAmount(2000L).addressId(1L)
                .orderType(Constants.OrderType.NORMAL).build();
    }

    private GoodsProvider.ProductInfo validInfo() {
        return GoodsProvider.ProductInfo.builder()
                .spuId(100L).skuId(200L).skuPrice(1000L).activityItemPrice(null)
                .spuOnShelf(true).activityValid(true).build();
    }

    @Test
    void createNormal_success() {
        when(sagaRepository.findByRequestId("req-1")).thenReturn(null);
        when(goodsProvider.validateProduct(100L, 200L, null)).thenReturn(validInfo());
        when(inventoryProvider.reserveInventory("req-1", 200L, null, 2)).thenReturn(99L);
        when(orderRepository.casUpdateStatus(anyLong(), eq(Constants.OrderStatus.CREATING), eq(Constants.OrderStatus.CREATED)))
                .thenReturn(1);

        CreateOrderResponseDTO resp = service.createOrder(normalRequest(), 1L);

        assertNotNull(resp);
        assertEquals(Constants.OrderStatus.CREATED, resp.getStatus());
        ArgumentCaptor<OrderCreateSaga> sagaCap = ArgumentCaptor.forClass(OrderCreateSaga.class);
        verify(sagaRepository, atLeastOnce()).update(sagaCap.capture());
        assertEquals(Constants.SagaStatus.COMPLETED, sagaCap.getValue().getSagaStatus());
        verify(domainEventPublisher).sendDelayMessage(anyString(), any(), anyInt());
        verify(orderApplicationService, never()).completeZeroPayOrder(anyLong());
        // 订单落库价格列
        ArgumentCaptor<Order> orderCap = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository).save(orderCap.capture());
        assertEquals(Long.valueOf(2000L), orderCap.getValue().getPayableAmount());
        assertEquals(Long.valueOf(2000L), orderCap.getValue().getOriginalAmount());
        assertEquals(Long.valueOf(0L), orderCap.getValue().getCouponDiscountAmount());
        assertNotNull(orderCap.getValue().getPriceSnapshotJson());
    }

    @Test
    void createGroup_groupReserveFails_compensates() {
        when(sagaRepository.findByRequestId("req-1")).thenReturn(null);
        GoodsProvider.ProductInfo groupInfo = GoodsProvider.ProductInfo.builder()
                .spuId(100L).skuId(200L).skuPrice(1000L).activityItemPrice(900L)
                .spuOnShelf(true).activityValid(true).groupSize(3).build();
        when(goodsProvider.validateProduct(100L, 200L, 300L)).thenReturn(groupInfo);
        when(inventoryProvider.reserveInventory("req-1", 200L, 300L, 2)).thenReturn(99L);
        when(groupBuyProvider.occupyTeamSeat(anyString(), anyLong(), anyLong(), anyLong(), anyString(),
                any(), any(), anyLong())).thenThrow(new AppException("GROUP_RESERVE_FAIL", "占团位失败"));

        CreateOrderCommandDTO req = normalRequest();
        req.setOrderType(Constants.OrderType.GROUP_BUY);
        req.setActivityId(300L);
        req.setGroupAction(Constants.GroupAction.OPEN_TEAM);
        req.setExpectedPayableAmount(1800L); // 活动价 900 * 2

        assertThrows(AppException.class, () -> service.createOrder(req, 1L));

        verify(groupBuyProvider).cancelGroupReservation("req-1", "SAGA_COMPENSATE");
        verify(inventoryProvider).cancelInventoryReservation("req-1", "SAGA_COMPENSATE");
    }

    @Test
    void createOrder_completed_idempotent() {
        Order existing = Order.create("req-1", 1L, Constants.OrderType.NORMAL, 100L, 200L,
                null, null, null, 2, 2000L, 1L);
        existing.setId(1000L);
        OrderCreateSaga saga = OrderCreateSaga.builder()
                .requestId("req-1").orderId(1000L).sagaStatus(Constants.SagaStatus.COMPLETED)
                .currentPhase(Constants.SagaPhase.COMPLETED).build();
        when(sagaRepository.findByRequestId("req-1")).thenReturn(saga);
        when(orderRepository.findById(1000L)).thenReturn(existing);

        CreateOrderResponseDTO resp = service.createOrder(normalRequest(), 1L);

        assertNotNull(resp);
        assertEquals(Constants.OrderStatus.CREATED, resp.getStatus());
        verify(inventoryProvider, never()).reserveInventory(anyString(), any(), any(), anyInt());
    }

    @Test
    void createOrder_compensating_continuesCompensate() {
        OrderCreateSaga saga = OrderCreateSaga.builder()
                .requestId("req-1").sagaStatus(Constants.SagaStatus.COMPENSATING)
                .currentPhase(Constants.SagaPhase.COMPENSATING).build();
        when(sagaRepository.findByRequestId("req-1")).thenReturn(saga);

        assertThrows(AppException.class, () -> service.createOrder(normalRequest(), 1L));
        verify(inventoryProvider, atMostOnce()).cancelInventoryReservation("req-1", "SAGA_COMPENSATE");
    }

    /** 5-A：期望应付金额与服务端权威报价不一致 → PRICE_CHANGED，不创建任何预留、不补偿 */
    @Test
    void createOrder_priceChanged_throwsWithoutReserve() {
        when(sagaRepository.findByRequestId("req-1")).thenReturn(null);
        when(goodsProvider.validateProduct(100L, 200L, null)).thenReturn(validInfo());

        CreateOrderCommandDTO req = normalRequest();
        req.setExpectedPayableAmount(9999L); // 与 2000 不一致

        assertThrows(PriceChangedException.class, () -> service.createOrder(req, 1L));

        verify(inventoryProvider, never()).reserveInventory(anyString(), any(), any(), anyInt());
        verify(groupBuyProvider, never()).occupyTeamSeat(any(), any(), any(), any(), any(), any(), any(), any());
        verify(inventoryProvider, never()).cancelInventoryReservation(anyString(), anyString());
        verify(orderRepository, never()).save(any(Order.class));
    }

    /** 5-A：零元订单（券后 payable=0）→ Saga 完成后走本地零元完成分支，不创建支付、不延时关单 */
    @Test
    void createNormal_zeroPay_completesLocally() {
        when(sagaRepository.findByRequestId("req-1")).thenReturn(null);
        GoodsProvider.ProductInfo info = GoodsProvider.ProductInfo.builder()
                .spuId(100L).skuId(200L).skuPrice(1000L)
                .spuOnShelf(true).activityValid(true).build();
        when(goodsProvider.validateProduct(100L, 200L, null)).thenReturn(info);
        // 券金额 = 商品金额 → 零元；STARTED 报价 preview
        when(marketingProvider.previewCoupon(1L, 5L, 100L, 1000L)).thenReturn(1000L);
        // COUPON_RESERVED 预留 + ORDER_CREATED 以预留金额生成快照
        when(marketingProvider.reserveCoupon("req-1", 1L, 5L, 100L, 1000L)).thenReturn(1000L);
        when(marketingProvider.queryCouponReservationDiscount("req-1")).thenReturn(1000L);
        when(inventoryProvider.reserveInventory("req-1", 200L, null, 1)).thenReturn(99L);
        when(orderRepository.casUpdateStatus(anyLong(), eq(Constants.OrderStatus.CREATING), eq(Constants.OrderStatus.CREATED)))
                .thenReturn(1);

        CreateOrderCommandDTO req = normalRequest();
        req.setQuantity(1);
        req.setUserCouponId(5L);
        req.setExpectedPayableAmount(0L);

        Order completed = Order.create("req-1", 1L, Constants.OrderType.NORMAL, 100L, 200L,
                null, null, null, 1, 0L, 1L);
        completed.setId(1000L);
        completed.setStatus(Constants.OrderStatus.WAIT_SHIP);
        when(orderRepository.findById(1000L)).thenReturn(completed);

        CreateOrderResponseDTO resp = service.createOrder(req, 1L);

        assertNotNull(resp);
        // 零元完成后返回 WAIT_SHIP（复用支付后状态推进）
        assertEquals(Constants.OrderStatus.WAIT_SHIP, resp.getStatus());
        // 券全链路：预留→查询预留金额→绑定
        verify(marketingProvider).reserveCoupon("req-1", 1L, 5L, 100L, 1000L);
        verify(marketingProvider).queryCouponReservationDiscount("req-1");
        verify(marketingProvider).bindCouponOrder("req-1", 1000L);
        verify(orderApplicationService).completeZeroPayOrder(1000L);
        // 零元不发送延时关单
        verify(domainEventPublisher, never()).sendDelayMessage(anyString(), any(), anyInt());
        // 落库订单 payable=0
        ArgumentCaptor<Order> orderCap = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository).save(orderCap.capture());
        assertEquals(Long.valueOf(0L), orderCap.getValue().getPayableAmount());
        assertTrue(orderCap.getValue().isZeroPay());
    }

    /** 5-B：券预留失败 → 失败返回，未占库存、不释放券 */
    @Test
    void createNormal_couponReserveFails_noReserve() {
        when(sagaRepository.findByRequestId("req-1")).thenReturn(null);
        GoodsProvider.ProductInfo info = GoodsProvider.ProductInfo.builder()
                .spuId(100L).skuId(200L).skuPrice(1000L)
                .spuOnShelf(true).activityValid(true).build();
        when(goodsProvider.validateProduct(100L, 200L, null)).thenReturn(info);
        when(marketingProvider.previewCoupon(1L, 5L, 100L, 1000L)).thenReturn(200L);
        when(marketingProvider.reserveCoupon("req-1", 1L, 5L, 100L, 1000L))
                .thenThrow(new AppException("COUPON_RESERVE_FAIL", "券预留失败"));

        CreateOrderCommandDTO req = normalRequest();
        req.setQuantity(1);
        req.setUserCouponId(5L);
        req.setExpectedPayableAmount(800L);

        assertThrows(AppException.class, () -> service.createOrder(req, 1L));

        verify(inventoryProvider, never()).reserveInventory(anyString(), any(), any(), anyInt());
        verify(marketingProvider, never()).releaseCouponReservation(anyString(), anyString());
    }

    /** 5-B：库存预留失败（券已预留）→ 补偿释放券 */
    @Test
    void createNormal_inventoryReserveFails_releasesCoupon() {
        when(sagaRepository.findByRequestId("req-1")).thenReturn(null);
        GoodsProvider.ProductInfo info = GoodsProvider.ProductInfo.builder()
                .spuId(100L).skuId(200L).skuPrice(1000L)
                .spuOnShelf(true).activityValid(true).build();
        when(goodsProvider.validateProduct(100L, 200L, null)).thenReturn(info);
        when(marketingProvider.previewCoupon(1L, 5L, 100L, 1000L)).thenReturn(200L);
        when(marketingProvider.reserveCoupon("req-1", 1L, 5L, 100L, 1000L)).thenReturn(200L);
        when(inventoryProvider.reserveInventory("req-1", 200L, null, 1))
                .thenThrow(new AppException("STOCK_INSUFFICIENT", "库存不足"));

        CreateOrderCommandDTO req = normalRequest();
        req.setQuantity(1);
        req.setUserCouponId(5L);
        req.setExpectedPayableAmount(800L);

        assertThrows(AppException.class, () -> service.createOrder(req, 1L));

        verify(marketingProvider).releaseCouponReservation("req-1", "SAGA_COMPENSATE");
        verify(marketingProvider, never()).bindCouponOrder(anyString(), anyLong());
    }

    /** 5-B：拼团团位预留失败（券已预留）→ 逆序补偿 group→inventory→coupon */
    @Test
    void createGroup_groupReserveFails_releasesAllResources() {
        when(sagaRepository.findByRequestId("req-1")).thenReturn(null);
        GoodsProvider.ProductInfo groupInfo = GoodsProvider.ProductInfo.builder()
                .spuId(100L).skuId(200L).skuPrice(1000L).activityItemPrice(800L)
                .spuOnShelf(true).activityValid(true).groupSize(3).build();
        when(goodsProvider.validateProduct(100L, 200L, 300L)).thenReturn(groupInfo);
        when(marketingProvider.previewCoupon(1L, 5L, 100L, 1600L)).thenReturn(300L);
        when(marketingProvider.reserveCoupon("req-1", 1L, 5L, 100L, 1600L)).thenReturn(300L);
        when(inventoryProvider.reserveInventory("req-1", 200L, 300L, 2)).thenReturn(99L);
        when(groupBuyProvider.occupyTeamSeat(anyString(), anyLong(), anyLong(), anyLong(), anyString(),
                any(), any(), anyLong())).thenThrow(new AppException("GROUP_RESERVE_FAIL", "占团位失败"));

        CreateOrderCommandDTO req = normalRequest();
        req.setOrderType(Constants.OrderType.GROUP_BUY);
        req.setActivityId(300L);
        req.setGroupAction(Constants.GroupAction.OPEN_TEAM);
        req.setQuantity(2);
        req.setUserCouponId(5L);
        req.setExpectedPayableAmount(1300L); // 1600 - 300

        assertThrows(AppException.class, () -> service.createOrder(req, 1L));

        verify(groupBuyProvider).cancelGroupReservation("req-1", "SAGA_COMPENSATE");
        verify(inventoryProvider).cancelInventoryReservation("req-1", "SAGA_COMPENSATE");
        verify(marketingProvider).releaseCouponReservation("req-1", "SAGA_COMPENSATE");
    }

    /** 5-B：券绑定失败 → 订单不能返回成功，逆序补偿 group→inventory→coupon */
    @Test
    void createNormal_couponBindFails_compensates() {
        when(sagaRepository.findByRequestId("req-1")).thenReturn(null);
        GoodsProvider.ProductInfo info = GoodsProvider.ProductInfo.builder()
                .spuId(100L).skuId(200L).skuPrice(1000L)
                .spuOnShelf(true).activityValid(true).build();
        when(goodsProvider.validateProduct(100L, 200L, null)).thenReturn(info);
        when(marketingProvider.previewCoupon(1L, 5L, 100L, 1000L)).thenReturn(200L);
        when(marketingProvider.reserveCoupon("req-1", 1L, 5L, 100L, 1000L)).thenReturn(200L);
        when(marketingProvider.queryCouponReservationDiscount("req-1")).thenReturn(200L);
        when(inventoryProvider.reserveInventory("req-1", 200L, null, 1)).thenReturn(99L);
        when(orderRepository.casUpdateStatus(1000L, Constants.OrderStatus.CREATING, Constants.OrderStatus.CREATE_FAILED))
                .thenReturn(1);
        doThrow(new AppException("COUPON_BIND_FAIL", "券绑定失败"))
                .when(marketingProvider).bindCouponOrder("req-1", 1000L);

        CreateOrderCommandDTO req = normalRequest();
        req.setQuantity(1);
        req.setUserCouponId(5L);
        req.setExpectedPayableAmount(800L);

        assertThrows(AppException.class, () -> service.createOrder(req, 1L));

        // 券绑定失败不得返回成功：必须补偿
        verify(inventoryProvider).cancelInventoryReservation("req-1", "SAGA_COMPENSATE");
        verify(marketingProvider).releaseCouponReservation("req-1", "SAGA_COMPENSATE");
        // 订单必须标记 CREATE_FAILED，不能返回成功
        verify(orderRepository).casUpdateStatus(1000L, Constants.OrderStatus.CREATING, Constants.OrderStatus.CREATE_FAILED);
    }
}
