package com.github.chenzm77.search.app.service;

import com.github.chenzm77.search.api.v1_0_0.dto.ProductItemDTO;
import com.github.chenzm77.search.api.v1_0_0.dto.ProductSearchRequestDTO;
import com.github.chenzm77.search.api.v1_0_0.dto.ProductSearchResultDTO;
import com.github.chenzm77.search.app.integration.inbound.event.ProductChangedEventMessage;
import com.github.chenzm77.search.app.integration.inbound.event.ProductSalesChangedEventMessage;
import com.github.chenzm77.search.domain.index.model.aggregate.SpuIndexDoc;
import com.github.chenzm77.search.domain.index.repository.SpuIndexRepository;
import com.github.chenzm77.search.domain.product.acl.MarketingPriceProvider;
import com.github.chenzm77.search.domain.product.model.vo.CouponPriceVO;
import com.github.chenzm77.search.domain.service.SearchDomainService;
import jakarta.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class SearchApplicationService {

    @Resource
    private SearchDomainService searchDomainService;

    @Resource
    private MarketingPriceProvider marketingPriceProvider;

    public ProductSearchResultDTO searchProducts(ProductSearchRequestDTO request, Long userId) {
        SpuIndexRepository.SearchResult result = searchDomainService.search(
                request == null ? null : request.getKeyword(),
                request == null ? null : request.getQueryType(),
                request == null ? null : request.getPage());
        java.util.List<ProductItemDTO> items = toProductItems(result.getItems());
        // 5-D：已登录用户本页一次批量补价（marketing 不可用降级公共价）
        if (userId != null && items != null && !items.isEmpty()) {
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
        java.util.List<Long> spuIds = items.stream().map(ProductItemDTO::getSpuId)
                .collect(java.util.stream.Collectors.toList());
        java.util.Map<Long, Long> normalMap = items.stream().collect(java.util.stream.Collectors.toMap(
                ProductItemDTO::getSpuId, ProductItemDTO::getMinPrice, (a, b) -> a));
        java.util.Map<Long, Long> groupMap = items.stream().collect(java.util.stream.Collectors.toMap(
                ProductItemDTO::getSpuId, ProductItemDTO::getActivityMinPrice, (a, b) -> a));
        try {
            java.util.Map<Long, CouponPriceVO> priceMap =
                    marketingPriceProvider.batchQueryBestPrice(userId, spuIds, normalMap, groupMap);
            for (ProductItemDTO item : items) {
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
            for (ProductItemDTO item : items) {
                item.setCouponAvailable(false);
                item.setCouponPriceUnavailable(true);
                item.setDisplayPrice(item.getSortPrice());
                item.setDisplayPriceType("NORMAL");
            }
        }
    }

    private String pickDisplayType(ProductItemDTO item, CouponPriceVO cp) {
        boolean hasCoupon = Boolean.TRUE.equals(item.getCouponAvailable());
        boolean hasGroup = item.getActivityMinPrice() != null;
        if (hasCoupon && hasGroup) return "GROUP_COUPON";
        if (hasCoupon) return "COUPON";
        if (hasGroup) return "GROUP";
        return "NORMAL";
    }

    public void handleProductChanged(ProductChangedEventMessage message) {
        Long spuId = message.getSpuId();
        String changeType = message.getChangeType();
        searchDomainService.handleProductChanged(spuId, changeType);
    }

    public void updateSalesProjection(ProductSalesChangedEventMessage message) {
        Long spuId = message.getSpuId();
        Long effective = message.getEffectiveSaleQuantity();
        Long refunded = message.getRefundedQuantity();
        Long net = message.getNetSaleQuantity();
        Long version = message.getProjectionVersion();
        searchDomainService.updateSalesProjection(spuId, effective, refunded, net, version);
    }

    private List<ProductItemDTO> toProductItems(List<SpuIndexDoc> docs) {
        if (docs == null) {
            return Collections.emptyList();
        }
        return docs.stream()
                .map(doc -> ProductItemDTO.builder()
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
