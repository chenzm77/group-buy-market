package com.github.chenzm77.search.domain.product.acl;

import com.github.chenzm77.search.domain.product.model.vo.ProductDetailVO;

public interface GoodsProvider {

    ProductDetailVO getProductDetail(Long spuId);
}
