package com.github.chenzm77.goods.app.service;

import com.github.chenzm77.goods.app.message.OrderReadyToShipMessage;
import com.github.chenzm77.goods.app.message.OrderRefundedMessage;
import com.github.chenzm77.goods.app.message.ProductSalesChangedMessage;
import com.github.chenzm77.goods.domain.event.publisher.DomainEventPublisher;
import com.github.chenzm77.goods.domain.sales.model.aggregate.ProductSalesStats;
import com.github.chenzm77.goods.domain.sales.repository.ProductSalesRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 阶段 3：销量投影（幂等 / 退款只加 refunded 不减 effective / 绝对值发布） */
@ExtendWith(MockitoExtension.class)
class SalesProjectionServiceTest {

    @Mock private ProductSalesRepository productSalesRepository;
    @Mock private DomainEventPublisher domainEventPublisher;

    private SalesProjectionService service;

    @BeforeEach
    void setUp() throws Exception {
        service = new SalesProjectionService();
        inject(service, "productSalesRepository", productSalesRepository);
        inject(service, "domainEventPublisher", domainEventPublisher);
    }

    private void inject(Object target, String field, Object value) throws Exception {
        java.lang.reflect.Field f = SalesProjectionService.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(target, value);
    }

    @Test
    void readyToShip_incrementsEffective() {
        when(productSalesRepository.existsEventLog(1L, "ORDER_READY_TO_SHIP")).thenReturn(false);
        when(productSalesRepository.findBySpuId(100L)).thenReturn(null); // 首次

        service.handleOrderReadyToShip(OrderReadyToShipMessage.builder()
                .orderId(1L).spuId(100L).skuId(200L).quantity(2).build());

        ArgumentCaptor<ProductSalesStats> cap = ArgumentCaptor.forClass(ProductSalesStats.class);
        verify(productSalesRepository).save(cap.capture());
        assertEquals(2L, cap.getValue().getEffectiveSaleQuantity());
        assertEquals(1L, cap.getValue().getVersion());
    }

    @Test
    void refund_onlyAddsRefunded_doesNotReduceEffective() {
        when(productSalesRepository.existsEventLog(1L, "ORDER_READY_TO_SHIP")).thenReturn(false);
        when(productSalesRepository.findBySpuId(100L)).thenReturn(null);
        service.handleOrderReadyToShip(OrderReadyToShipMessage.builder()
                .orderId(1L).spuId(100L).skuId(200L).quantity(5).build());

        // 退款 2 件
        ProductSalesStats stats = ProductSalesStats.builder()
                .spuId(100L).effectiveSaleQuantity(5L).refundedQuantity(0L).version(1L).build();
        when(productSalesRepository.existsEventLog(1L, "ORDER_REFUNDED")).thenReturn(false);
        when(productSalesRepository.findBySpuId(100L)).thenReturn(stats);
        service.handleOrderRefunded(OrderRefundedMessage.builder()
                .refundId("r1").orderId(1L).spuId(100L).skuId(200L).quantity(2).build());

        ArgumentCaptor<ProductSalesStats> cap = ArgumentCaptor.forClass(ProductSalesStats.class);
        verify(productSalesRepository, times(2)).save(cap.capture());
        ProductSalesStats saved = cap.getValue();
        assertEquals(5L, saved.getEffectiveSaleQuantity()); // effective 不减
        assertEquals(2L, saved.getRefundedQuantity());
        assertEquals(3L, saved.net());
    }

    @Test
    void duplicateEvent_ignored() {
        when(productSalesRepository.existsEventLog(1L, "ORDER_READY_TO_SHIP")).thenReturn(true);

        service.handleOrderReadyToShip(OrderReadyToShipMessage.builder()
                .orderId(1L).spuId(100L).skuId(200L).quantity(2).build());

        verify(productSalesRepository, never()).save(any());
        verify(domainEventPublisher, never()).publish(anyString(), anyString(), any());
    }

    @Test
    void publishesAbsoluteValue() {
        when(productSalesRepository.existsEventLog(1L, "ORDER_READY_TO_SHIP")).thenReturn(false);
        when(productSalesRepository.findBySpuId(100L)).thenReturn(null);

        service.handleOrderReadyToShip(OrderReadyToShipMessage.builder()
                .orderId(1L).spuId(100L).skuId(200L).quantity(3).build());

        ArgumentCaptor<ProductSalesChangedMessage> cap = ArgumentCaptor.forClass(ProductSalesChangedMessage.class);
        verify(domainEventPublisher).publish(eq("goods.event.topic"), eq("ProductSalesChanged"), cap.capture());
        assertEquals(3L, cap.getValue().getEffectiveSaleQuantity());
        assertEquals(1L, cap.getValue().getProjectionVersion());
    }
}
