package com.github.chenzm77.goods.domain.acl;

import com.github.chenzm77.goods.domain.product.model.vo.SaleableInventoryVO;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** 库存服务防腐层（批量查询可售库存/活动限额） */
public interface InventoryStockProvider {

    void initializeActivityQuotas(Long activityId, Map<Long, Integer> quotas);

    CompletableFuture<List<SaleableInventoryVO>> batchQuerySaleableInventoryAsync(List<Long> skuIds, Long activityId);
}
