package com.github.chenzm77.goods.domain.service.impl;

import com.github.chenzm77.goods.domain.activity.model.aggregate.Activity;
import com.github.chenzm77.goods.domain.activity.service.ActivityDomainService;
import com.github.chenzm77.goods.domain.product.acl.GroupBuyActivityStatsProvider;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.acl.InventoryStockProvider;
import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.model.vo.GroupBuyShopDetail;
import com.github.chenzm77.goods.domain.product.model.vo.ProductIndexSnapshot;
import com.github.chenzm77.goods.domain.product.model.vo.SaleableInventoryVO;

import java.util.List;
import java.util.Map;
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

    @Resource
    private InventoryStockProvider inventoryStockProvider;

    @Override
    public ProductDetailResult queryProductDetail(Long spuId) {
        Spu spu = productDomainService.getProductDetail(spuId);
        Activity activity = activityDomainService.getCurrentActivity(spuId);
        GroupBuyShopDetail groupBuyDetail = activity == null ? null
                : groupBuyActivityStatsProvider.queryShopDetail(activity.getId());

        // v2.1：一次批量查询库存/活动限额（inventory 不可用显式标记，禁止把 null 当 0）
        Map<Long, SaleableInventoryVO> stockMap = new java.util.HashMap<>();
        boolean inventoryAvailable = true;
        if (spu.getSkus() != null && !spu.getSkus().isEmpty()) {
            java.util.List<Long> skuIds = spu.getSkus().stream().map(Sku::getId)
                    .collect(java.util.stream.Collectors.toList());
            try {
                java.util.List<SaleableInventoryVO> list = inventoryStockProvider
                        .batchQuerySaleableInventory(skuIds, activity == null ? null : activity.getId());
                if (list != null) {
                    for (SaleableInventoryVO v : list) {
                        stockMap.put(v.getSkuId(), v);
                    }
                }
            } catch (Exception e) {
                inventoryAvailable = false;
            }
        }
        return new ProductDetailResult(spu, activity, groupBuyDetail, stockMap, inventoryAvailable);
    }

    @Override
    public ProductIndexSnapshot queryProductIndexSnapshot(Long spuId) {
        Spu spu = productDomainService.getProductDetail(spuId);
        Activity activity = activityDomainService.getCurrentActivity(spuId);
        List<ProductIndexSnapshot.SkuPrice> skuPrices =
                spu.getSkus() == null ? java.util.Collections.emptyList()
                        : spu.getSkus().stream()
                                .map(s -> ProductIndexSnapshot.SkuPrice.builder()
                                        .skuId(s.getId()).price(s.getPrice()).status(s.getStatus()).build())
                                .collect(java.util.stream.Collectors.toList());
        ProductIndexSnapshot.ActivityIndex activityIndex = null;
        if (activity != null) {
            activityIndex = ProductIndexSnapshot.ActivityIndex.builder()
                    .activityId(activity.getId()).status(activity.getStatus())
                    .startTime(activity.getStartTime()).endTime(activity.getEndTime())
                    .items(activity.getItems() == null ? java.util.Collections.emptyList()
                            : activity.getItems().stream()
                                    .map(i -> ProductIndexSnapshot.ActivityItemIndex.builder()
                                            .skuId(i.getSkuId()).activityPrice(i.getSeckillPrice()).build())
                                    .collect(java.util.stream.Collectors.toList()))
                    .build();
        }
        // v2.1 阶段 2：销量暂以 spu.sales 为初始值；阶段 3 切到 product_sales_stats 投影
        long effective = spu.getSales() == null ? 0L : spu.getSales();
        ProductIndexSnapshot.SalesIndex sales = ProductIndexSnapshot.SalesIndex.builder()
                .effective(effective).refunded(0L).net(effective).version(0L).build();
        return ProductIndexSnapshot.builder()
                .spuId(spu.getId()).name(spu.getName()).tags(spu.getTags()).mainImage(spu.getMainImage())
                .status(spu.getStatus()).createTime(spu.getCreateTime())
                .skuPrices(skuPrices).activity(activityIndex).sales(sales)
                .build();
    }
}
