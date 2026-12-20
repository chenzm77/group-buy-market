package com.github.chenzm77.search.app.service;

import java.util.concurrent.CompletableFuture;
import com.github.chenzm77.search.api.dto.ProductItemDTO;
import com.github.chenzm77.search.api.dto.ProductSearchRequestDTO;
import com.github.chenzm77.search.api.dto.ProductSearchResultDTO;
import com.github.chenzm77.search.app.acl.CouponPriceVO;
import com.github.chenzm77.search.app.acl.GoodsProvider;
import com.github.chenzm77.search.app.acl.MarketingPriceProvider;
import com.github.chenzm77.search.app.integration.inbound.event.ProductChangedEventMessage;
import com.github.chenzm77.search.app.integration.inbound.event.ProductSalesChangedEventMessage;
import com.github.chenzm77.search.domain.index.model.aggregate.PricePeriod;
import com.github.chenzm77.search.domain.index.model.aggregate.SpuIndexDoc;
import com.github.chenzm77.search.domain.index.repository.SpuIndexRepository;
import com.github.chenzm77.search.domain.service.SearchDomainService;
import io.opentelemetry.context.Context;
import jakarta.annotation.Resource;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class SearchApplicationService {

    @Resource
    private SearchDomainService searchDomainService;

    @Resource
    private GoodsProvider goodsProvider;

    @Resource
    private MarketingPriceProvider marketingPriceProvider;

    public CompletableFuture<ProductSearchResultDTO> searchProducts(ProductSearchRequestDTO request, Long userId) {
        long queryTime = Instant.now().getEpochSecond();
        Context trace = Context.current();
        // 营销依赖本页命中结果，在 ES 回调线程之外发起 RPC，不占用 Dubbo 工作线程等待。
        return searchDomainService.searchAsync(
                request == null ? null : request.getKeyword(),
                request == null ? null : request.getQueryType(),
                request == null ? null : request.getPage(), queryTime)
                .thenComposeAsync(trace.wrapFunction(result -> buildPage(result, queryTime, userId)));
    }

    private CompletableFuture<ProductSearchResultDTO> buildPage(SpuIndexRepository.SearchResult result,
                                                               long queryTime, Long userId) {
        List<ProductItemDTO> items = result.getItems().stream().map(doc -> toProductItem(doc, queryTime)).toList();
        ProductSearchResultDTO page = ProductSearchResultDTO.builder()
                .items(items)
                .total(result.getTotal())
                .totalPages(result.getTotalPages())
                .currentPage(result.getCurrentPage())
                .build();
        if (userId == null || items.isEmpty()) {
            return CompletableFuture.completedFuture(page);
        }

        List<Long> spuIds = items.stream().map(ProductItemDTO::getSpuId).toList();
        Map<Long, Long> normalPrices = new HashMap<>();
        Map<Long, Long> groupPrices = new HashMap<>();
        for (ProductItemDTO item : items) {
            normalPrices.put(item.getSpuId(), item.getMinPrice());
            groupPrices.put(item.getSpuId(), item.getActivityMinPrice());
        }
        long start = System.nanoTime();
        CompletableFuture<Map<Long, CouponPriceVO>> pricing;
        try {
            pricing = marketingPriceProvider.batchQueryBestPriceAsync(userId, spuIds, normalPrices, groupPrices);
        } catch (RuntimeException error) {
            // 选版或创建 Dubbo 引用时也可能同步失败，沿用相同的公共价降级逻辑。
            pricing = CompletableFuture.failedFuture(error);
        }
        return pricing.handle(Context.current().wrapFunction((prices, error) -> {
            long elapsedMs = (System.nanoTime() - start) / 1_000_000;
            if (error != null) {
                log.warn("event=search.coupon_price.fallback elapsedMs={} itemCount={} exceptionType={}",
                        elapsedMs, items.size(), error.getClass().getSimpleName());
                items.forEach(item -> item.setCouponPriceUnavailable(true));
                return page;
            }
            log.debug("event=search.coupon_price.completed elapsedMs={} itemCount={}", elapsedMs, items.size());
            for (ProductItemDTO item : items) {
                CouponPriceVO coupon = prices == null ? null : prices.get(item.getSpuId());
                boolean group = item.getActivityStatus() == 1;
                if (coupon == null || !Boolean.TRUE.equals(coupon.getCouponAvailable())) {
                    continue;
                }
                Long price = group ? coupon.getGroupCouponPrice() : coupon.getNormalCouponPrice();
                if (price != null && item.getSortPrice() != null) {
                    item.setCouponAvailable(true);
                    item.setBestCouponDiscount(coupon.getDiscountAmount());
                    item.setCouponMinPrice(coupon.getNormalCouponPrice());
                    item.setGroupCouponMinPrice(coupon.getGroupCouponPrice());
                    item.setDisplayPrice(price);
                    item.setDisplayPriceType(group ? "GROUP_COUPON" : "COUPON");
                }
            }
            return page;
        }));
    }

    public void handleProductChanged(ProductChangedEventMessage message) {
        Long spuId = message.getSpuId();
        if ("SPU_DELETED".equals(message.getChangeType())) {
            searchDomainService.deleteSpuIndex(spuId);
        } else {
            rebuildSpuIndex(spuId);
        }
    }

    public void updateSalesProjection(ProductSalesChangedEventMessage message) {
        Long spuId = message.getSpuId();
        if (!searchDomainService.updateSalesIfPresent(spuId, message.getEffectiveSaleQuantity(),
                message.getProjectionVersion())) {
            // 销量先到才需要拉商品。补建期间可能已经有人建档，不能把商品字段再覆盖一次。
            searchDomainService.restoreMissingSales(goodsProvider.getProductIndexSnapshot(spuId),
                    message.getEffectiveSaleQuantity(), message.getProjectionVersion());
        }
    }

    private void rebuildSpuIndex(Long spuId) {
        searchDomainService.rebuildSpuIndex(spuId, goodsProvider.getProductIndexSnapshot(spuId));
    }

    private ProductItemDTO toProductItem(SpuIndexDoc doc, long queryTime) {
        PricePeriod period = doc.getPricePeriods().stream().filter(p -> p.contains(queryTime)).findFirst().orElseThrow();
        boolean group = period.activityId() != null;
        return ProductItemDTO.builder()
                .spuId(doc.getSpuId()).spuName(doc.getSpuName()).mainImage(doc.getMainImage())
                .minPrice(doc.getMinPrice()).activityMinPrice(group ? period.price() : null)
                .sortPrice(period.price()).displayPrice(period.price()).displayPriceType(group ? "GROUP" : "NORMAL")
                .activityStatus(group ? 1 : 0).sales(doc.getSales())
                .couponAvailable(false).couponPriceUnavailable(false).build();
    }
}
