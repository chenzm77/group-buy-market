package com.github.chenzm77.goods.domain.service;

import com.github.chenzm77.goods.domain.activity.model.aggregate.Activity;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.vo.GroupBuyShopDetail;

public interface GoodsDomainService {

    ProductDetailResult queryProductDetail(Long spuId);

    class ProductDetailResult {
        private final Spu spu;
        private final Activity activity;
        private final GroupBuyShopDetail groupBuyDetail;

        public ProductDetailResult(Spu spu, Activity activity, GroupBuyShopDetail groupBuyDetail) {
            this.spu = spu;
            this.activity = activity;
            this.groupBuyDetail = groupBuyDetail;
        }

        public Spu getSpu() { return spu; }
        public Activity getActivity() { return activity; }
        public GroupBuyShopDetail getGroupBuyDetail() { return groupBuyDetail; }
    }
}
