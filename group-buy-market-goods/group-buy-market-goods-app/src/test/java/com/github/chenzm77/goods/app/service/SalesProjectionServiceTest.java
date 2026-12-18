package com.github.chenzm77.goods.app.service;

import com.github.chenzm77.goods.app.integration.inbound.event.OrderReadyToShipEventMessage;
import com.github.chenzm77.goods.app.integration.outbound.event.ProductSalesChangedEvent;
import com.github.chenzm77.goods.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.goods.domain.sales.model.aggregate.ProductSalesStats;
import com.github.chenzm77.goods.domain.sales.service.SalesDomainService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SalesProjectionServiceTest {
    @Mock private SalesDomainService salesDomainService;
    @Mock private IntegrationMessagePublisher publisher;
    private SalesProjectionService service;

    @BeforeEach
    void setUp() {
        service = new SalesProjectionService();
        ReflectionTestUtils.setField(service, "salesDomainService", salesDomainService);
        ReflectionTestUtils.setField(service, "integrationMessagePublisher", publisher);
    }

    @Test
    void changedProjectionPublishesAbsoluteValueWithVersionDedupKey() {
        when(salesDomainService.applyReadyToShip(1L, 100L, 3)).thenReturn(
                ProductSalesStats.builder().spuId(100L).effectiveSaleQuantity(5L)
                        .version(7L).build());

        service.handleOrderReadyToShip(OrderReadyToShipEventMessage.builder()
                .orderId(1L).spuId(100L).totalQuantity(3).build());

        ArgumentCaptor<ProductSalesChangedEvent> event =
                ArgumentCaptor.forClass(ProductSalesChangedEvent.class);
        verify(publisher).publish(eq("goods-event-topic"), eq("ProductSalesChanged"), event.capture(),
                eq("100"), eq("ProductSalesChanged:100:7"), eq("100"));
        assertEquals(5L, event.getValue().getEffectiveSaleQuantity());
        assertEquals(7L, event.getValue().getProjectionVersion());
    }

    @Test
    void duplicateProjectionDoesNotPublish() {
        when(salesDomainService.applyReadyToShip(1L, 100L, 3)).thenReturn(null);

        service.handleOrderReadyToShip(OrderReadyToShipEventMessage.builder()
                .orderId(1L).spuId(100L).totalQuantity(3).build());

        verifyNoInteractions(publisher);
    }
}
