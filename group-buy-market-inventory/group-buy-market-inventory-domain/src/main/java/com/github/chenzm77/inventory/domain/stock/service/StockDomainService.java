package com.github.chenzm77.inventory.domain.stock.service;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.inventory.domain.stock.model.aggregate.Stock;
import com.github.chenzm77.inventory.domain.stock.repository.StockRepository;
import com.github.chenzm77.inventory.types.enums.ResponseCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/** SKU 库存查询和总量调整。 */
@Service
@RequiredArgsConstructor
public class StockDomainService {

    private final StockRepository stockRepository;

    public Stock getStock(Long skuId) {
        Stock stock = stockRepository.findBySkuId(skuId);
        if (stock == null) {
            throw new AppException(
                    ResponseCode.STOCK_NOT_FOUND.getCode(),
                    ResponseCode.STOCK_NOT_FOUND.getInfo(),
                    ResponseCode.STOCK_NOT_FOUND.getCategory());
        }
        return stock;
    }

    @Transactional
    public Stock setSkuStock(Long skuId, Integer totalStock) {
        if (skuId == null || skuId <= 0 || totalStock == null || totalStock < 0) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "SKU ID 必须为正数，库存总量不能为负数",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }
        stockRepository.setTotalStock(skuId, totalStock, Instant.now().getEpochSecond());
        Stock stock = getStock(skuId);
        if (totalStock < (long) stock.getLockedStock() + stock.getSoldStock()) {
            throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), "库存总量不能小于已锁定和已售数量之和",
                    ResponseCode.STOCK_INSUFFICIENT.getCategory());
        }
        return stock;
    }
}
