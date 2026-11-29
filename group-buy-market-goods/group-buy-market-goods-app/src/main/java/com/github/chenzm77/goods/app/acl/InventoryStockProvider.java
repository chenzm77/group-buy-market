package com.github.chenzm77.goods.app.acl;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** 初始化拼团额度并查询 SKU 的可售库存和剩余额度。 */
public interface InventoryStockProvider {

    void initializeActivityQuotas(Long activityId, Map<Long, Integer> quotas);

    CompletableFuture<List<SaleableInventoryVO>> batchQuerySaleableInventoryAsync(List<Long> skuIds, Long activityId);
}
