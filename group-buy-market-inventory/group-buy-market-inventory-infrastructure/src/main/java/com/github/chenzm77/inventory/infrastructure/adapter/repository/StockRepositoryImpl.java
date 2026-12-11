package com.github.chenzm77.inventory.infrastructure.adapter.repository;

import com.github.chenzm77.inventory.domain.stock.model.aggregate.Stock;
import com.github.chenzm77.inventory.domain.stock.repository.StockRepository;
import com.github.chenzm77.inventory.infrastructure.dao.mapper.StockMapper;
import com.github.chenzm77.inventory.infrastructure.dao.po.StockPO;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;

@Repository
public class StockRepositoryImpl implements StockRepository {

    @Resource
    private StockMapper stockMapper;

    @Override
    public java.util.List<Stock> findBySkuIds(java.util.List<Long> skuIds) {
        if (skuIds == null || skuIds.isEmpty()) return java.util.Collections.emptyList();
        return stockMapper.selectBySkuIds(skuIds).stream().map(this::toEntity).collect(java.util.stream.Collectors.toList());
    }

    @Override
    public Stock findBySkuId(Long skuId) {
        StockPO po = stockMapper.selectBySkuId(skuId);
        return po == null ? null : toEntity(po);
    }

    @Override
    public void save(Stock stock) {
        stockMapper.insert(toPO(stock));
    }

    @Override
    public void setTotalStock(Long skuId, int totalStock, long updateTime) {
        stockMapper.setTotalStock(skuId, totalStock, updateTime);
    }

    @Override
    public int lockStock(Long skuId, Integer quantity) {
        return stockMapper.updateLockStock(skuId, quantity);
    }

    @Override
    public int confirmStock(Long skuId, Integer quantity) {
        return stockMapper.updateConfirmStock(skuId, quantity);
    }

    @Override
    public int releaseStock(Long skuId, Integer quantity) {
        return stockMapper.updateReleaseStock(skuId, quantity);
    }

    @Override
    public int refundStock(Long skuId, Integer quantity) {
        return stockMapper.updateRefundStock(skuId, quantity);
    }

    @Override
    public int markReturnedStockUnavailable(Long skuId, Integer quantity, boolean sold) {
        return stockMapper.updateReturnedStockUnavailable(skuId, quantity, sold);
    }

    private Stock toEntity(StockPO po) {
        return Stock.builder()
                .skuId(po.getSkuId())
                .totalStock(po.getTotalStock()).availableStock(po.getAvailableStock())
                .lockedStock(po.getLockedStock()).soldStock(po.getSoldStock()).unavailableStock(po.getUnavailableStock())
                .createTime(po.getCreateTime()).updateTime(po.getUpdateTime())
                .build();
    }

    private StockPO toPO(Stock stock) {
        StockPO po = new StockPO();
        po.setSkuId(stock.getSkuId());
        po.setTotalStock(stock.getTotalStock());
        po.setAvailableStock(stock.getAvailableStock());
        po.setLockedStock(stock.getLockedStock());
        po.setSoldStock(stock.getSoldStock());
        po.setUnavailableStock(stock.getUnavailableStock());
        po.setCreateTime(stock.getCreateTime());
        po.setUpdateTime(stock.getUpdateTime());
        return po;
    }
}
