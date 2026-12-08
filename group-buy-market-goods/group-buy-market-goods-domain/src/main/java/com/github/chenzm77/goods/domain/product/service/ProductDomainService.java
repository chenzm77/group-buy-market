package com.github.chenzm77.goods.domain.product.service;

import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.model.entity.SpecKey;

import java.util.List;

public interface ProductDomainService {

    /** 加载完整 SPU 聚合；不存在时抛出领域异常。 */
    Spu requireSpu(Long spuId);

    Long createSpu(Spu spu);

    void updateSpu(Spu spu);

    void replaceSpuSpecs(Long spuId, List<SpecKey> specKeys);

    void deleteSpu(Long spuId);

    Long createSku(Sku sku, List<Long> specValueIds);

    void updateSku(Sku sku);

    /** 返回被删除 SKU 所属的 SPU，重复删除返回 null。 */
    Long deleteSku(Long skuId);

}
