package com.github.chenzm77.goods.infrastructure.cache;

import com.github.chenzm77.goods.api.dto.ProductDetailRequestDTO;

/** Benchmark-only Dubbo endpoint with the application's real request DTO. */
public interface GoodsProbe {
    String echo(ProductDetailRequestDTO request);
    String snapshot(ProductDetailRequestDTO request);
}
