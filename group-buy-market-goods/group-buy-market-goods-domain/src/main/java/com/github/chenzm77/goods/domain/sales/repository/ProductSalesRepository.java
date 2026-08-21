package com.github.chenzm77.goods.domain.sales.repository;

import com.github.chenzm77.goods.domain.sales.model.aggregate.ProductSalesStats;
import com.github.chenzm77.goods.domain.sales.model.entity.SalesEventLog;

public interface ProductSalesRepository {

    ProductSalesStats findBySpuId(Long spuId);

    /** 数据库原子累加，避免同一 SPU 的并发订单互相覆盖销量。 */
    ProductSalesStats applyDelta(Long spuId, long effectiveDelta, long refundedDelta, long updateTime);

    /** 同一 orderId+messageType 仅首次插入成功；用于决定是否推进销量。 */
    boolean tryInsertEventLog(SalesEventLog log);
}
