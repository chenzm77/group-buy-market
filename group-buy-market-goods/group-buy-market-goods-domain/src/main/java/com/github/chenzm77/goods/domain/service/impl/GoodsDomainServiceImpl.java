package com.github.chenzm77.goods.domain.service.impl;

import com.github.chenzm77.goods.domain.activity.model.aggregate.Activity;
import com.github.chenzm77.goods.domain.activity.service.ActivityDomainService;
import com.github.chenzm77.goods.domain.product.acl.GroupBuyActivityStatsProvider;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.vo.GroupBuyShopDetail;
import com.github.chenzm77.goods.domain.product.service.ProductDomainService;
import com.github.chenzm77.goods.domain.service.GoodsDomainService;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;

@Service
public class GoodsDomainServiceImpl implements GoodsDomainService {

    @Resource
    private ProductDomainService productDomainService;

    @Resource
    private ActivityDomainService activityDomainService;

    @Resource
    private GroupBuyActivityStatsProvider groupBuyActivityStatsProvider;

    @Override
    public ProductDetailResult queryProductDetail(Long spuId) {
        Spu spu = productDomainService.getProductDetail(spuId);
        Activity activity = activityDomainService.getCurrentActivity(spuId);
        GroupBuyShopDetail groupBuyDetail = activity == null ? null
                : groupBuyActivityStatsProvider.queryShopDetail(activity.getId());
        return new ProductDetailResult(spu, activity, groupBuyDetail);
    }
}
