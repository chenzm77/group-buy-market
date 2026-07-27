package com.github.chenzm77.goods.domain.product.repository;

import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.model.entity.SpecKey;

import java.util.List;

public interface ProductRepository {

    Spu findById(Long spuId);

    void save(Spu spu);

    void update(Spu spu);

    void delete(Long spuId);

    void saveSku(Sku sku);

    void updateSku(Sku sku);

    void deleteSku(Long skuId);

    List<SpecKey> querySpecKeysBySpuId(Long spuId);

    void saveSpecKeys(List<SpecKey> specKeys);

    void deleteSpecKeysBySpuId(Long spuId);
}
