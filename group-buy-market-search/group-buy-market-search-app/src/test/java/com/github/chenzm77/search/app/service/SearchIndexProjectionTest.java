package com.github.chenzm77.search.app.service;

import com.github.chenzm77.search.app.acl.GoodsProvider;
import com.github.chenzm77.search.app.integration.inbound.event.ProductChangedEventMessage;
import com.github.chenzm77.search.app.integration.inbound.event.ProductSalesChangedEventMessage;
import com.github.chenzm77.search.domain.index.repository.SpuIndexRepository;
import com.github.chenzm77.search.domain.product.model.vo.ProductIndexVO;
import com.github.chenzm77.search.domain.service.impl.SearchDomainServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class SearchIndexProjectionTest {
    private final GoodsProvider goodsProvider = mock(GoodsProvider.class);
    private final SpuIndexRepository spuIndexRepository = mock(SpuIndexRepository.class);
    private final SearchApplicationService applicationService = new SearchApplicationService();

    @BeforeEach
    void setUp() {
        SearchDomainServiceImpl domainService = new SearchDomainServiceImpl();
        ReflectionTestUtils.setField(domainService, "spuIndexRepository", spuIndexRepository);
        ReflectionTestUtils.setField(applicationService, "searchDomainService", domainService);
        ReflectionTestUtils.setField(applicationService, "goodsProvider", goodsProvider);
    }

    @Test
    void productChangedRebuildsFromGoodsSnapshot() {
        supplyGoodsSnapshot();

        applicationService.handleProductChanged(ProductChangedEventMessage.builder()
                .spuId(42L).changeType("SPU_UPDATED").build());

        verify(goodsProvider).getProductIndexSnapshot(42L);
        verifySnapshotSaved();
    }

    @Test
    void productDeletedRemovesIndexWithoutCallingGoods() {
        applicationService.handleProductChanged(ProductChangedEventMessage.builder()
                .spuId(42L).changeType("SPU_DELETED").build());

        verify(spuIndexRepository).delete(42L);
        verifyNoInteractions(goodsProvider);
    }

    @Test
    void salesEventWithExistingIndexOnlyUpdatesSales() {
        when(spuIndexRepository.updateSalesIfPresent(42L, 20L, 2L)).thenReturn(true);

        applicationService.updateSalesProjection(salesEvent());

        verify(spuIndexRepository).updateSalesIfPresent(42L, 20L, 2L);
        verifyNoMoreInteractions(spuIndexRepository);
        verifyNoInteractions(goodsProvider);
    }

    @Test
    void salesEventWithMissingIndexRebuildsFromGoodsSnapshot() {
        when(spuIndexRepository.updateSalesIfPresent(42L, 20L, 2L)).thenReturn(false);
        supplyGoodsSnapshot();

        applicationService.updateSalesProjection(salesEvent());

        verify(goodsProvider).getProductIndexSnapshot(42L);
        verifySnapshotSaved();
    }

    private ProductSalesChangedEventMessage salesEvent() {
        return ProductSalesChangedEventMessage.builder().spuId(42L)
                .effectiveSaleQuantity(20L).projectionVersion(2L).build();
    }

    private void supplyGoodsSnapshot() {
        when(goodsProvider.getProductIndexSnapshot(42L)).thenReturn(ProductIndexVO.builder()
                .spuId(42L).status(1).activities(List.of())
                .sales(ProductIndexVO.SalesIndex.builder().effective(30L).version(3L).build())
                .build());
    }

    private void verifySnapshotSaved() {
        verify(spuIndexRepository).save(argThat(doc -> Long.valueOf(42L).equals(doc.getSpuId())
                && Long.valueOf(30L).equals(doc.getSales())
                && Long.valueOf(3L).equals(doc.getProjectionVersion())));
    }
}
