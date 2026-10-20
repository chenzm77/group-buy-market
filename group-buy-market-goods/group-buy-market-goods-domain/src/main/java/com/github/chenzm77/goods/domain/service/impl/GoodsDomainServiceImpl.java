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
import io.opentelemetry.context.Context;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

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
    public CompletableFuture<ProductDetailResult> queryProductDetailAsync(Long userId, Long spuId) {
        Context requestContext = Context.current();
        Spu spu = productDomainService.requireSpu(spuId);
        Activity activity = activityDomainService.getCurrentActivity(spuId);
        Long activityId = activity == null ? null : activity.getId();

        // 三个 RPC 互不依赖，先全部发出，再等待它们的完成通知；不占用线程阻塞等待。
        CompletableFuture<GroupBuyShopDetail> groupBuyFuture = activity == null
                ? CompletableFuture.completedFuture(null)
                : groupBuyActivityStatsProvider.queryShopDetailAsync(activityId);
        List<Long> skuIds = spu.getSkus() == null ? Collections.emptyList()
                : spu.getSkus().stream().map(Sku::getId).toList();
        CompletableFuture<List<SaleableInventoryVO>> inventoryFuture = skuIds.isEmpty()
                ? CompletableFuture.completedFuture(Collections.emptyList())
                : inventoryStockProvider.batchQuerySaleableInventoryAsync(skuIds, activityId);
        CompletableFuture<List<AvailableCouponInfo>> couponFuture = userId == null
                ? CompletableFuture.completedFuture(Collections.emptyList())
                : marketingCouponProvider.queryAvailableCouponsAsync(userId, spuId);

        // 远程请求在途时，原业务线程继续完成本地销量查询。
        ProductSalesStats salesStats = productSalesRepository.findBySpuId(spuId);
        long sales = salesStats == null ? 0L : salesStats.net();

        // handle 让单个附加信息查询失败时仍能组装详情；各块保留原来的降级语义。
        return CompletableFuture.allOf(groupBuyFuture, inventoryFuture, couponFuture)
                .handle(requestContext.wrapFunction((ignored, error) ->
                        assembleDetail(userId, spu, activity, sales, groupBuyFuture, inventoryFuture, couponFuture)));
    }

    private ProductDetailResult assembleDetail(Long userId, Spu spu, Activity activity, long sales,
                                               CompletableFuture<GroupBuyShopDetail> groupBuyFuture,
                                               CompletableFuture<List<SaleableInventoryVO>> inventoryFuture,
                                               CompletableFuture<List<AvailableCouponInfo>> couponFuture) {
        // 仅在 allOf 完成后调用；这些 join 只取已完成结果，不会阻塞线程。
        GroupBuyShopDetail groupBuyDetail = groupBuyFuture.join();
        Map<Long, SaleableInventoryVO> stockMap = new java.util.HashMap<>();
        boolean inventoryAvailable = true;
        try {
            List<SaleableInventoryVO> list = inventoryFuture.join();
            if (list != null) {
                for (SaleableInventoryVO v : list) {
                    stockMap.put(v.getSkuId(), v);
                }
            }
        } catch (Exception e) {
            inventoryAvailable = false;
            log.warn("event=goods.detail.inventory_unavailable spuId={} exceptionType={}",
                    spu.getId(), failureType(e));
        }

        List<AvailableCouponInfo> coupons = Collections.emptyList();
        boolean couponInfoAvailable = true;
        try {
            List<AvailableCouponInfo> queried = couponFuture.join();
            coupons = queried == null ? Collections.emptyList() : queried;
        } catch (Exception e) {
            // 券只影响个性化展示。Marketing 短暂不可用时保留商品详情，并显式告诉调用方本块已降级。
            couponInfoAvailable = false;
            log.warn("event=goods.detail.coupon_unavailable spuId={} userId={} exceptionType={}",
                    spu.getId(), userId, failureType(e));
        }
        return new ProductDetailResult(spu, activity, groupBuyDetail, stockMap, inventoryAvailable,
                sales, coupons, couponInfoAvailable);
    }

    private String failureType(Throwable error) {
        while (error instanceof CompletionException && error.getCause() != null) {
            error = error.getCause();
        }
        return error.getClass().getSimpleName();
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
