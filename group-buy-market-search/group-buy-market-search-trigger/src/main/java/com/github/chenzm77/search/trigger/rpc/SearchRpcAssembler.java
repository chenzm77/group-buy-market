package com.github.chenzm77.search.trigger.rpc;

import com.github.chenzm77.search.api.dto.ProductItemDTO;
import com.github.chenzm77.search.api.dto.ProductSearchRequestDTO;
import com.github.chenzm77.search.api.dto.ProductSearchResultDTO;
import com.github.chenzm77.search.app.model.query.ProductSearchQuery;
import com.github.chenzm77.search.app.model.result.ProductSearchItem;
import com.github.chenzm77.search.app.model.result.ProductSearchResult;

import java.util.stream.Collectors;

/** RPC 契约与内部模型的显式适配；只转换数据，不承接事务或业务规则。 */
final class SearchRpcAssembler {

    private SearchRpcAssembler() {
    }

    static ProductSearchQuery toQuery(ProductSearchRequestDTO request) {
        if (request == null) return null;
        return ProductSearchQuery.builder().keyword(request.getKeyword()).queryType(request.getQueryType())
                .page(request.getPage()).build();
    }

    static ProductSearchResultDTO toResponse(ProductSearchResult result) {
        return ProductSearchResultDTO.builder().total(result.getTotal()).totalPages(result.getTotalPages())
                .currentPage(result.getCurrentPage()).items(result.getItems().stream()
                        .map(SearchRpcAssembler::toItem).collect(Collectors.toList())).build();
    }

    static ProductItemDTO toItem(ProductSearchItem item) {
        return ProductItemDTO.builder()
                .spuId(item.getSpuId())
                .spuName(item.getSpuName())
                .mainImage(item.getMainImage())
                .minPrice(item.getMinPrice())
                .activityMinPrice(item.getActivityMinPrice())
                .sortPrice(item.getSortPrice())
                .sales(item.getSales())
                .activityStatus(item.getActivityStatus())
                .couponMinPrice(item.getCouponMinPrice())
                .groupCouponMinPrice(item.getGroupCouponMinPrice())
                .displayPrice(item.getDisplayPrice())
                .displayPriceType(item.getDisplayPriceType())
                .bestCouponDiscount(item.getBestCouponDiscount())
                .couponAvailable(item.getCouponAvailable())
                .couponPriceUnavailable(item.getCouponPriceUnavailable())
                .build();
    }
}

