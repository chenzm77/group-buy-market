package com.github.chenzm77.goods.infrastructure.adapter.repository;

import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.model.entity.SpecKey;
import com.github.chenzm77.goods.domain.product.model.entity.SpecValue;
import com.github.chenzm77.goods.domain.product.model.valueobject.SkuSpec;
import com.github.chenzm77.goods.infrastructure.dao.mapper.SkuMapper;
import com.github.chenzm77.goods.infrastructure.dao.mapper.SpecKeyMapper;
import com.github.chenzm77.goods.infrastructure.dao.mapper.SpecValueMapper;
import com.github.chenzm77.goods.infrastructure.dao.mapper.SpuMapper;
import com.github.chenzm77.goods.infrastructure.dao.po.SpecKeyPO;
import com.github.chenzm77.goods.infrastructure.dao.po.SpecValuePO;
import com.github.chenzm77.goods.infrastructure.dao.po.SpuPO;
import com.github.chenzm77.goods.types.exception.AppException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.doThrow;

class ProductRepositoryImplTest {
    private final SpuMapper spuMapper = mock(SpuMapper.class);
    private final SkuMapper skuMapper = mock(SkuMapper.class);
    private final SpecKeyMapper specKeyMapper = mock(SpecKeyMapper.class);
    private final SpecValueMapper specValueMapper = mock(SpecValueMapper.class);
    private ProductRepositoryImpl repository;

    @BeforeEach
    void setUp() {
        reset(spuMapper, skuMapper, specKeyMapper, specValueMapper);
        repository = new ProductRepositoryImpl();
        ReflectionTestUtils.setField(repository, "spuMapper", spuMapper);
        ReflectionTestUtils.setField(repository, "skuMapper", skuMapper);
        ReflectionTestUtils.setField(repository, "specKeyMapper", specKeyMapper);
        ReflectionTestUtils.setField(repository, "specValueMapper", specValueMapper);
    }

    @Test
    void saveBackfillsGeneratedIdsThroughTheSpecHierarchy() {
        doAnswer(invocation -> {
            invocation.<SpuPO>getArgument(0).setId(100L);
            return null;
        }).when(spuMapper).insert(any(SpuPO.class));
        doAnswer(invocation -> {
            invocation.<SpecKeyPO>getArgument(0).setId(200L);
            return null;
        }).when(specKeyMapper).insert(any(SpecKeyPO.class));
        doAnswer(invocation -> {
            invocation.<SpecValuePO>getArgument(0).setId(300L);
            return null;
        }).when(specValueMapper).insert(any(SpecValuePO.class));

        SpecValue red = SpecValue.builder().specValue("红色").sortOrder(1).build();
        SpecKey color = SpecKey.builder().specName("颜色").sortOrder(1)
                .values(Collections.singletonList(red)).build();
        Spu spu = Spu.builder().name("纯棉短袖")
                .carouselImages(Collections.emptyList())
                .detailImages(Collections.emptyList())
                .tags(Collections.emptyList())
                .specKeys(Collections.singletonList(color))
                .build();

        repository.save(spu);

        assertEquals(100L, spu.getId());
        assertEquals(100L, color.getSpuId());
        assertEquals(200L, color.getId());
        assertEquals(100L, red.getSpuId());
        assertEquals(200L, red.getSpecKeyId());
        assertEquals(300L, red.getId());
        verify(specValueMapper).insert(any(SpecValuePO.class));
    }

    @Test
    void saveSkuTranslatesDuplicateSpecSignatureToBusinessError() {
        doThrow(new DuplicateKeyException("uk_sku_spu_spec"))
                .when(skuMapper).insert(any(com.github.chenzm77.goods.infrastructure.dao.po.SkuPO.class));
        Sku sku = Sku.builder()
                .spuId(100L)
                .specs(Collections.singletonList(SkuSpec.builder()
                        .specKeyId(1L).specName("颜色")
                        .specValueId(11L).specValue("红色").build()))
                .specSignature("1:11")
                .price(9900L)
                .status(1)
                .build();

        assertThrows(AppException.class, () -> repository.saveSku(sku));
    }
}
