package com.github.chenzm77.goods.domain.product.service;

import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.model.entity.SpecKey;

import java.util.List;

public interface ProductDomainService {

    /** 加载完整 SPU 聚合；不存在时抛出领域异常。 */
    Spu requireSpu(Long spuId);

    void createSpu(Spu spu);

    void updateSpu(Spu spu);

    void deleteSpu(Long spuId);

    void createSku(Sku sku);

    void updateSku(Sku sku);

    void deleteSku(Long skuId);

    void validateSkuSpec(Long spuId, Sku sku, List<SpecKey> specKeys);
}
