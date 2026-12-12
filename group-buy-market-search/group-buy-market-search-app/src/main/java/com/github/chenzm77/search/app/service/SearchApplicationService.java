package com.github.chenzm77.search.app.service;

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

    public ProductSearchResultDTO searchProducts(ProductSearchRequestDTO request, Long userId) {
        long queryTime = Instant.now().getEpochSecond();
        SpuIndexRepository.SearchResult result = searchDomainService.search(
                request == null ? null : request.getKeyword(),
                request == null ? null : request.getQueryType(),
                request == null ? null : request.getPage(), queryTime);
        List<ProductItemDTO> items = result.getItems().stream().map(doc -> toProductItem(doc, queryTime)).toList();
        // 5-D：已登录用户本页一次批量补价（marketing 不可用降级公共价）
        if (userId != null && !items.isEmpty()) {
            applyCouponPrice(items, userId);
        }
        return ProductSearchResultDTO.builder()
                .items(items)
                .total(result.getTotal())
                .totalPages(result.getTotalPages())
                .currentPage(result.getCurrentPage())
                .build();
    }

    /** 个性化券后价：一页一次批量 RPC；marketing 失败/超时 → 公共价 + couponPriceUnavailable */
    private void applyCouponPrice(java.util.List<ProductItemDTO> items, Long userId) {
        List<Long> spuIds = items.stream().map(ProductItemDTO::getSpuId).toList();
        Map<Long, Long> normalPrices = new HashMap<>();
        Map<Long, Long> groupPrices = new HashMap<>();
        for (ProductItemDTO item : items) {
            normalPrices.put(item.getSpuId(), item.getMinPrice());
            groupPrices.put(item.getSpuId(), item.getActivityMinPrice());
        }
        try {
            Map<Long, CouponPriceVO> prices = marketingPriceProvider.batchQueryBestPrice(userId, spuIds, normalPrices, groupPrices);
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
        } catch (Exception e) {
            log.warn("event=search.coupon_price.fallback userId={} itemCount={} exceptionType={}",
                    userId, items.size(), e.getClass().getSimpleName());
            items.forEach(item -> item.setCouponPriceUnavailable(true));
        }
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
