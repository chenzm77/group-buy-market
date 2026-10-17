package com.github.chenzm77.goods.domain.service.impl;

import com.github.chenzm77.goods.domain.acl.GroupBuyActivityStatsProvider;
import com.github.chenzm77.goods.domain.acl.InventoryStockProvider;
import com.github.chenzm77.goods.domain.acl.MarketingCouponProvider;
import com.github.chenzm77.goods.domain.activity.model.aggregate.Activity;
import com.github.chenzm77.goods.domain.activity.service.ActivityDomainService;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.model.vo.AvailableCouponInfo;
import com.github.chenzm77.goods.domain.product.model.vo.GroupBuyShopDetail;
import com.github.chenzm77.goods.domain.product.model.vo.ProductIndexSnapshot;
import com.github.chenzm77.goods.domain.product.model.vo.SaleableInventoryVO;
import com.github.chenzm77.goods.domain.product.service.ProductDomainService;
import com.github.chenzm77.goods.domain.sales.model.aggregate.ProductSalesStats;
import com.github.chenzm77.goods.domain.sales.repository.ProductSalesRepository;
import com.github.chenzm77.goods.domain.service.GoodsDomainService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.Map;

@Slf4j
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

    @Resource
    private MarketingCouponProvider marketingCouponProvider;

    @Resource
    private ProductSalesRepository productSalesRepository;

    @Override
    public ProductDetailResult queryProductDetail(Long userId, Long spuId) {
        Spu spu = productDomainService.requireSpu(spuId);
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
                log.warn("event=goods.detail.inventory_unavailable spuId={} exceptionType={}", spuId, e.getClass().getSimpleName());
            }
        }

        ProductSalesStats salesStats = productSalesRepository.findBySpuId(spuId);
        long sales = salesStats == null ? 0L : salesStats.net();

        List<AvailableCouponInfo> coupons = Collections.emptyList();
        boolean couponInfoAvailable = true;
        if (userId != null) {
            try {
                List<AvailableCouponInfo> queried = marketingCouponProvider.queryAvailableCoupons(userId, spuId);
                coupons = queried == null ? Collections.emptyList() : queried;
            } catch (Exception e) {
                // 券只影响个性化展示。Marketing 短暂不可用时保留商品详情，并显式告诉调用方本块已降级。
                couponInfoAvailable = false;
                log.warn("event=goods.detail.coupon_unavailable spuId={} userId={} exceptionType={}",
                        spuId, userId, e.getClass().getSimpleName());
            }
        }
        return new ProductDetailResult(spu, activity, groupBuyDetail, stockMap, inventoryAvailable,
                sales, coupons, couponInfoAvailable);
    }

    @Override
    public ProductIndexSnapshot queryProductIndexSnapshot(Long spuId) {
        Spu spu = productDomainService.requireSpu(spuId);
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
        ProductSalesStats stats = productSalesRepository.findBySpuId(spuId);
        long effective = stats == null || stats.getEffectiveSaleQuantity() == null
                ? 0L : stats.getEffectiveSaleQuantity();
        long refunded = stats == null || stats.getRefundedQuantity() == null
                ? 0L : stats.getRefundedQuantity();
        long version = stats == null || stats.getVersion() == null ? 0L : stats.getVersion();
        ProductIndexSnapshot.SalesIndex sales = ProductIndexSnapshot.SalesIndex.builder()
                .effective(effective).refunded(refunded).net(Math.max(0L, effective - refunded))
                .version(version).build();
        return ProductIndexSnapshot.builder()
                .spuId(spu.getId()).name(spu.getName()).tags(spu.getTags()).mainImage(spu.getMainImage())
                .status(spu.getStatus()).createTime(spu.getCreateTime())
                .skuPrices(skuPrices).activity(activityIndex).sales(sales)
                .build();
    }
}
