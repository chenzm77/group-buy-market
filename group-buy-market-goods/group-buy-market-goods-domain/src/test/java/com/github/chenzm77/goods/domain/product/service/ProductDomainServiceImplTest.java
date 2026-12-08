package com.github.chenzm77.goods.domain.product.service;

import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.model.entity.SpecKey;
import com.github.chenzm77.goods.domain.product.model.entity.SpecValue;
import com.github.chenzm77.goods.domain.product.repository.ProductRepository;
import com.github.chenzm77.goods.domain.product.service.impl.ProductDomainServiceImpl;
import com.github.chenzm77.common.exception.AppException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProductDomainServiceImplTest {
    private final ProductRepository repository = mock(ProductRepository.class);
    private ProductDomainServiceImpl service;

    @BeforeEach
    void setUp() {
        reset(repository);
        service = new ProductDomainServiceImpl();
        ReflectionTestUtils.setField(service, "productRepository", repository);
    }

    @Test
    void deletingSkuReturnsItsStoredOwner() {
        when(repository.findSkuById(51L)).thenReturn(Sku.builder().id(51L).spuId(100L).build(), (Sku) null);
        assertEquals(100L, service.deleteSku(51L));
        assertNull(service.deleteSku(51L));
        verify(repository).deleteSku(51L);
    }

    @Test
    void rejectsMultipleValuesFromTheSameSpecKey() {
        SpecKey color = SpecKey.builder()
                .id(1L)
                .spuId(100L)
                .specName("颜色")
                .values(Arrays.asList(
                        SpecValue.builder().id(11L).specKeyId(1L).specValue("红色").build(),
                        SpecValue.builder().id(12L).specKeyId(1L).specValue("黑色").build()))
                .build();
        Sku sku = Sku.builder()
                .spuId(100L)
                .build();
        when(repository.findById(100L)).thenReturn(com.github.chenzm77.goods.domain.product.model.aggregate.Spu
                .builder().id(100L).specKeys(Collections.singletonList(color)).build());
        when(repository.querySpecKeysBySpuId(100L)).thenReturn(Collections.singletonList(color));

        assertThrows(AppException.class,
                () -> service.createSku(sku, Arrays.asList(11L, 12L)));
    }

    @Test
    void createsCanonicalSpecCombinationAndReturnsGeneratedSkuId() {
        SpecKey color = SpecKey.builder().id(1L).spuId(100L).specName("颜色")
                .values(Collections.singletonList(
                        SpecValue.builder().id(11L).specKeyId(1L).specValue("红色").build()))
                .build();
        SpecKey size = SpecKey.builder().id(2L).spuId(100L).specName("尺码")
                .values(Collections.singletonList(
                        SpecValue.builder().id(21L).specKeyId(2L).specValue("M").build()))
                .build();
        when(repository.findById(100L)).thenReturn(com.github.chenzm77.goods.domain.product.model.aggregate.Spu
                .builder().id(100L).skus(Collections.emptyList()).build());
        when(repository.querySpecKeysBySpuId(100L)).thenReturn(Arrays.asList(size, color));
        doAnswer(invocation -> {
            invocation.<Sku>getArgument(0).setId(500L);
            return null;
        }).when(repository).saveSku(any(Sku.class));
        Sku sku = Sku.builder().spuId(100L).price(9900L).build();

        Long skuId = service.createSku(sku, Arrays.asList(21L, 11L));

        assertEquals(500L, skuId);
        assertEquals("1:11|2:21", sku.getSpecSignature());
        assertEquals("颜色", sku.getSpecs().get(0).getSpecName());
        assertEquals("M", sku.getSpecs().get(1).getSpecValue());
        verify(repository).saveSku(sku);
    }
}
