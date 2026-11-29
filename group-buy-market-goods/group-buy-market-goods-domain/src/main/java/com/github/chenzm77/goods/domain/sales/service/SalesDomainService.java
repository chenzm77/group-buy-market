package com.github.chenzm77.goods.domain.sales.service;

import com.github.chenzm77.goods.domain.sales.model.aggregate.ProductSalesStats;

/** SPU 销量读模型在 Goods 上下文内的业务规则。 */
public interface SalesDomainService {

    ProductSalesStats findStatsBySpuId(Long spuId);

    ProductSalesStats applyReadyToShip(Long orderId, Long spuId, Integer quantity);

    ProductSalesStats applyRefunded(Long orderId, Long spuId, Integer quantity);
}
