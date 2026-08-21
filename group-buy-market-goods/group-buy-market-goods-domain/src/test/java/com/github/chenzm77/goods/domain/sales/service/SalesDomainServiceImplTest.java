package com.github.chenzm77.goods.domain.sales.service;

import com.github.chenzm77.goods.domain.sales.model.aggregate.ProductSalesStats;
import com.github.chenzm77.goods.domain.sales.repository.ProductSalesRepository;
import com.github.chenzm77.goods.domain.sales.service.impl.SalesDomainServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SalesDomainServiceImplTest {
    private final ProductSalesRepository repository = mock(ProductSalesRepository.class);
    private SalesDomainServiceImpl service;

    @BeforeEach
    void setUp() {
        reset(repository);
        service = new SalesDomainServiceImpl();
        ReflectionTestUtils.setField(service, "productSalesRepository", repository);
    }

    @Test
    void readyToShipCreatesProjectionAndRecordsIdempotencyLog() {
        when(repository.tryInsertEventLog(any())).thenReturn(true);
        when(repository.applyDelta(eq(100L), eq(2L), eq(0L), anyLong())).thenReturn(
                ProductSalesStats.builder().spuId(100L).effectiveSaleQuantity(2L)
                        .refundedQuantity(0L).version(1L).build());

        ProductSalesStats result = service.applyReadyToShip(1L, 100L, 2);

        assertEquals(2L, result.getEffectiveSaleQuantity());
        assertEquals(1L, result.getVersion());
        verify(repository).tryInsertEventLog(any());
        verify(repository).applyDelta(eq(100L), eq(2L), eq(0L), anyLong());
    }

    @Test
    void duplicateEventReturnsNullWithoutChangingProjection() {
        when(repository.tryInsertEventLog(any())).thenReturn(false);

        assertNull(service.applyReadyToShip(1L, 100L, 2));
        verify(repository, never()).applyDelta(anyLong(), anyLong(), anyLong(), anyLong());
    }
}
