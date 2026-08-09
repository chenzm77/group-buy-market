package com.github.chenzm77.goods.domain.product.acl;

import com.github.chenzm77.goods.domain.product.model.vo.SaleableInventoryVO;

import java.util.List;

/** 库存服务防腐层（批量查询可售库存/活动限额） */
public interface InventoryStockProvider {

    List<SaleableInventoryVO> batchQuerySaleableInventory(List<Long> skuIds, Long activityId);
}
