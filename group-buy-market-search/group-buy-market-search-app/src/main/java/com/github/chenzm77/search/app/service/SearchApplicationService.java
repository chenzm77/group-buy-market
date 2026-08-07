package com.github.chenzm77.search.app.service;

import com.github.chenzm77.search.api.dto.ProductItemDTO;
import com.github.chenzm77.search.api.dto.ProductSearchRequestDTO;
import com.github.chenzm77.search.api.dto.ProductSearchResultDTO;
import com.github.chenzm77.search.domain.index.model.aggregate.SpuIndexDoc;
import com.github.chenzm77.search.domain.index.repository.SpuIndexRepository;
import com.github.chenzm77.search.domain.service.SearchDomainService;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class SearchApplicationService {

    @Resource
    private SearchDomainService searchDomainService;

    public ProductSearchResultDTO searchProducts(ProductSearchRequestDTO request) {
        SpuIndexRepository.SearchResult result = searchDomainService.search(
                request == null ? null : request.getKeyword(),
                request == null ? null : request.getQueryType(),
                request == null ? null : request.getPage());
        return ProductSearchResultDTO.builder()
                .items(toProductItems(result.getItems()))
                .total(result.getTotal())
                .totalPages(result.getTotalPages())
                .currentPage(result.getCurrentPage())
                .build();
    }

    public void handleProductChanged(Long spuId, String changeType) {
        searchDomainService.handleProductChanged(spuId, changeType);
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
