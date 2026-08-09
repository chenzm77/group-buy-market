package com.github.chenzm77.goods.domain.sales.repository;

import com.github.chenzm77.goods.domain.sales.model.aggregate.ProductSalesStats;
import com.github.chenzm77.goods.domain.sales.model.entity.SalesEventLog;

public interface ProductSalesRepository {

    ProductSalesStats findBySpuId(Long spuId);

    void save(ProductSalesStats stats);

    /** 消费日志幂等：同一 orderId+messageType 已消费则跳过 */
    boolean existsEventLog(Long orderId, String messageType);

    void insertEventLog(SalesEventLog log);
}
