package com.github.chenzm77.inventory.domain.service;

import com.github.chenzm77.inventory.domain.stock.model.aggregate.Stock;

public interface StockDomainService {

    /** 查询库存 */
    Stock getStock(Long skuId);

}
