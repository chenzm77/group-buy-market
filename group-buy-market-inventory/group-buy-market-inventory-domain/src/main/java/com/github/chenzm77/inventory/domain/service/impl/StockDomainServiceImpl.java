package com.github.chenzm77.inventory.domain.service.impl;

import com.github.chenzm77.inventory.domain.service.StockDomainService;
import com.github.chenzm77.inventory.domain.stock.model.aggregate.Stock;
import com.github.chenzm77.inventory.domain.stock.repository.StockRepository;
import com.github.chenzm77.inventory.types.enums.ResponseCode;
import com.github.chenzm77.inventory.types.exception.AppException;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;

/** 库存上下文内部的单聚合查询；订单资源 TCC 由 Application 编排。 */
@Service
public class StockDomainServiceImpl implements StockDomainService {

    @Resource
    private StockRepository stockRepository;

    @Override
    public Stock getStock(Long skuId) {
        Stock stock = stockRepository.findBySkuId(skuId);
        if (stock == null) {
            throw new AppException(ResponseCode.STOCK_NOT_FOUND.getCode(),
                    ResponseCode.STOCK_NOT_FOUND.getInfo());
        }
        return stock;
    }
}
