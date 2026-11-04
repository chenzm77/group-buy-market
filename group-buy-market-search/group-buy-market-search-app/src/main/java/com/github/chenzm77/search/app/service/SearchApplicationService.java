package com.github.chenzm77.search.app.service;

import com.github.chenzm77.search.app.model.query.ProductSearchQuery;
import com.github.chenzm77.search.app.model.result.ProductSearchItem;
import com.github.chenzm77.search.app.model.result.ProductSearchResult;
import com.github.chenzm77.search.domain.index.model.aggregate.SpuIndexDoc;
import com.github.chenzm77.search.domain.index.repository.SpuIndexRepository;
import com.github.chenzm77.search.domain.product.acl.MarketingPriceProvider;
import com.github.chenzm77.search.domain.product.model.vo.CouponPriceVO;
import com.github.chenzm77.search.domain.service.SearchDomainService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Service
public class SearchApplicationService {

    @Resource
    private SearchDomainService searchDomainService;

    @Resource
    private MarketingPriceProvider marketingPriceProvider;

    public ProductSearchResult searchProducts(ProductSearchQuery request, Long userId) {
        SpuIndexRepository.SearchResult result = searchDomainService.search(
                request == null ? null : request.getKeyword(),
                request == null ? null : request.getQueryType(),
                request == null ? null : request.getPage());
        java.util.List<ProductSearchItem> items = toProductItems(result.getItems());
        // 5-D：已登录用户本页一次批量补价（marketing 不可用降级公共价）
        if (userId != null && items != null && !items.isEmpty()) {
            applyCouponPrice(items, userId);
        }
        return ProductSearchResult.builder()
                .items(items)
                .total(result.getTotal())
                .totalPages(result.getTotalPages())
                .currentPage(result.getCurrentPage())
                .build();
    }

    /** 个性化券后价：一页一次批量 RPC；marketing 失败/超时 → 公共价 + couponPriceUnavailable */
    private void applyCouponPrice(java.util.List<ProductSearchItem> items, Long userId) {
        java.util.List<Long> spuIds = items.stream().map(ProductSearchItem::getSpuId)
                .collect(java.util.stream.Collectors.toList());
        java.util.Map<Long, Long> normalMap = items.stream().collect(java.util.stream.Collectors.toMap(
                ProductSearchItem::getSpuId, ProductSearchItem::getMinPrice, (a, b) -> a));
        java.util.Map<Long, Long> groupMap = items.stream().collect(java.util.stream.Collectors.toMap(
                ProductSearchItem::getSpuId, ProductSearchItem::getActivityMinPrice, (a, b) -> a));
        try {
            java.util.Map<Long, CouponPriceVO> priceMap =
                    marketingPriceProvider.batchQueryBestPrice(userId, spuIds, normalMap, groupMap);
            for (ProductSearchItem item : items) {
                CouponPriceVO cp = priceMap == null ? null : priceMap.get(item.getSpuId());
                if (cp == null || !Boolean.TRUE.equals(cp.getCouponAvailable())) {
                    item.setCouponAvailable(false);
                    item.setCouponPriceUnavailable(false);
                    item.setDisplayPrice(item.getSortPrice());
                    item.setDisplayPriceType(pickDisplayType(item, null));
                    continue;
                }
                item.setCouponAvailable(true);
                item.setBestCouponDiscount(cp.getDiscountAmount());
                item.setCouponMinPrice(cp.getNormalCouponPrice());
                item.setGroupCouponMinPrice(cp.getGroupCouponPrice());
                item.setDisplayPriceType(pickDisplayType(item, cp));
                Long disp = item.getCouponMinPrice();
                if (disp != null) {
                    item.setDisplayPrice(disp);
                } else {
                    item.setDisplayPrice(item.getSortPrice());
                }
            }
        } catch (Exception e) {
            log.warn("event=search.coupon_price.fallback userId={} itemCount={} exceptionType={}",
                    userId, items.size(), e.getClass().getSimpleName());
            // marketing 不可用降级：公共价
            for (ProductSearchItem item : items) {
                item.setCouponAvailable(false);
                item.setCouponPriceUnavailable(true);
                item.setDisplayPrice(item.getSortPrice());
                item.setDisplayPriceType("NORMAL");
            }
        }
    }

    private String pickDisplayType(ProductSearchItem item, CouponPriceVO cp) {
        boolean hasCoupon = Boolean.TRUE.equals(item.getCouponAvailable());
        boolean hasGroup = item.getActivityMinPrice() != null;
        if (hasCoupon && hasGroup) return "GROUP_COUPON";
        if (hasCoupon) return "COUPON";
        if (hasGroup) return "GROUP";
        return "NORMAL";
    }

    public void handleProductChanged(Long spuId, String changeType) {
        searchDomainService.handleProductChanged(spuId, changeType);
    }

    public void updateSalesProjection(Long spuId, Long effective, Long refunded, Long net, Long version) {
        searchDomainService.updateSalesProjection(spuId, effective, refunded, net, version);
    }

    private List<ProductSearchItem> toProductItems(List<SpuIndexDoc> docs) {
        if (docs == null) {
            return Collections.emptyList();
        }
        return docs.stream()
                .map(doc -> ProductSearchItem.builder()
                        .spuId(doc.getSpuId())
                        .spuName(doc.getSpuName())
                        .mainImage(doc.getMainImage())
                        .minPrice(doc.getMinPrice())
                        .activityMinPrice(doc.getActivityMinPrice())
                        .sortPrice(doc.getSortPrice())
                        .sales(doc.getSales())
                        .activityStatus(doc.getActivityStatus())
                        .build())
                .collect(Collectors.toList());
    }
}
