package com.github.chenzm77.goods.app.port;

import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;

/** 详情页共享的商品基础资料，包含 SKU 和规格。 */
public interface ProductDetailCache {
    Spu requireSpu(long spuId);

    void invalidate(long spuId);
}
