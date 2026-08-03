package com.github.chenzm77.search.trigger.rpc;

import com.github.chenzm77.search.api.ISearchService;
import com.github.chenzm77.search.api.dto.ProductSearchRequestDTO;
import com.github.chenzm77.search.api.dto.ProductSearchResultDTO;
import com.github.chenzm77.search.app.service.SearchApplicationService;
import org.apache.dubbo.config.annotation.DubboService;

import javax.annotation.Resource;

@DubboService(version = "1.0.0")
public class SearchServiceRpc implements ISearchService {

    @Resource
    private SearchApplicationService searchApplicationService;

    @Override
    public ProductSearchResultDTO searchProducts(ProductSearchRequestDTO request) {
        return searchApplicationService.searchProducts(request);
    }
}
