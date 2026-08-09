package com.github.chenzm77.goods.domain.service;

import com.github.chenzm77.goods.domain.activity.model.aggregate.Activity;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.vo.GroupBuyShopDetail;
import com.github.chenzm77.goods.domain.product.model.vo.ProductIndexSnapshot;
import com.github.chenzm77.goods.domain.product.model.vo.SaleableInventoryVO;

import java.util.Map;

public interface GoodsDomainService {

    ProductDetailResult queryProductDetail(Long spuId);

    /** v2.1：搜索索引专用快照（只读本地商品/活动配置，不依赖远程服务） */
    ProductIndexSnapshot queryProductIndexSnapshot(Long spuId);

    class ProductDetailResult {
        private final Spu spu;
        private final Activity activity;
        private final GroupBuyShopDetail groupBuyDetail;
        private final Map<Long, SaleableInventoryVO> stockMap;
        private final boolean inventoryAvailable;

        public ProductDetailResult(Spu spu, Activity activity, GroupBuyShopDetail groupBuyDetail,
                                   Map<Long, SaleableInventoryVO> stockMap, boolean inventoryAvailable) {
            this.spu = spu;
            this.activity = activity;
            this.groupBuyDetail = groupBuyDetail;
            this.stockMap = stockMap;
            this.inventoryAvailable = inventoryAvailable;
        }

        public Spu getSpu() { return spu; }
        public Activity getActivity() { return activity; }
        public GroupBuyShopDetail getGroupBuyDetail() { return groupBuyDetail; }
        public Map<Long, SaleableInventoryVO> getStockMap() { return stockMap; }
        public boolean isInventoryAvailable() { return inventoryAvailable; }
    }
}
