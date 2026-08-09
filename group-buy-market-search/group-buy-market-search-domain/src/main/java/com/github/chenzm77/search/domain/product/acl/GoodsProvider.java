package com.github.chenzm77.search.domain.product.acl;

import com.github.chenzm77.search.domain.product.model.vo.ProductIndexVO;

public interface GoodsProvider {

    /** v2.1：调 goods 专用索引快照（不再使用重的商品详情接口） */
    ProductIndexVO getProductIndexSnapshot(Long spuId);
}
