package com.github.chenzm77.inventory.domain.stock.repository;

import com.github.chenzm77.inventory.domain.stock.model.aggregate.Stock;

public interface StockRepository {

    Stock findBySkuId(Long skuId);

    /** 批量查询库存 */
    java.util.List<Stock> findBySkuIds(java.util.List<Long> skuIds);

    void save(Stock stock);

    /** 原子初始化库存或调整总量，保留已锁定和已售数量。 */
    void setTotalStock(Long skuId, int totalStock, long updateTime);

    /** CAS更新: 锁定库存 availableStock-quantity, lockedStock+quantity */
    int lockStock(Long skuId, Integer quantity);

    /** CAS更新: 确认库存 lockedStock-quantity, soldStock+quantity */
    int confirmStock(Long skuId, Integer quantity);

    /** CAS更新: 释放库存 lockedStock-quantity, availableStock+quantity */
    int releaseStock(Long skuId, Integer quantity);

    /** CAS更新: 退款退回 soldStock-quantity, availableStock+quantity */
    int refundStock(Long skuId, Integer quantity);
    int markReturnedStockUnavailable(Long skuId, Integer quantity, boolean sold);
}
