package com.github.chenzm77.goods.domain.service;

import com.github.chenzm77.goods.domain.activity.model.aggregate.Activity;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.vo.GroupBuyShopDetail;
import com.github.chenzm77.goods.domain.product.model.vo.AvailableCouponInfo;
import com.github.chenzm77.goods.domain.product.model.vo.ProductIndexSnapshot;
import com.github.chenzm77.goods.domain.product.model.vo.SaleableInventoryVO;

import java.util.Map;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public interface GoodsDomainService {

    CompletableFuture<ProductDetailResult> queryProductDetailAsync(Long userId, Long spuId);

    /** v2.1：搜索索引专用快照（只读本地商品/活动配置，不依赖远程服务） */
    ProductIndexSnapshot queryProductIndexSnapshot(Long spuId);

    class ProductDetailResult {
        private final Spu spu;
        private final Activity activity;
        private final GroupBuyShopDetail groupBuyDetail;
        private final Map<Long, SaleableInventoryVO> stockMap;
        private final boolean inventoryAvailable;
        private final long sales;
        private final List<AvailableCouponInfo> availableCoupons;
        private final boolean couponInfoAvailable;

        public ProductDetailResult(Spu spu, Activity activity, GroupBuyShopDetail groupBuyDetail,
                                   Map<Long, SaleableInventoryVO> stockMap, boolean inventoryAvailable,
                                   long sales, List<AvailableCouponInfo> availableCoupons,
                                   boolean couponInfoAvailable) {
            this.spu = spu;
            this.activity = activity;
            this.groupBuyDetail = groupBuyDetail;
            this.stockMap = stockMap;
            this.inventoryAvailable = inventoryAvailable;
            this.sales = sales;
            this.availableCoupons = availableCoupons;
            this.couponInfoAvailable = couponInfoAvailable;
        }

        public Spu getSpu() { return spu; }
        public Activity getActivity() { return activity; }
        public GroupBuyShopDetail getGroupBuyDetail() { return groupBuyDetail; }
        public Map<Long, SaleableInventoryVO> getStockMap() { return stockMap; }
        public boolean isInventoryAvailable() { return inventoryAvailable; }
        public long getSales() { return sales; }
        public List<AvailableCouponInfo> getAvailableCoupons() { return availableCoupons; }
        public boolean isCouponInfoAvailable() { return couponInfoAvailable; }
    }
}
