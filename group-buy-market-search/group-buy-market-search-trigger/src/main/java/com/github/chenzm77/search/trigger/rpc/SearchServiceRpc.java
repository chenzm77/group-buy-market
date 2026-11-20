package com.github.chenzm77.search.trigger.rpc;

import com.github.chenzm77.search.api.v1_0_0.ISearchService;
import com.github.chenzm77.search.api.v1_0_0.dto.ProductSearchRequestDTO;
import com.github.chenzm77.search.api.v1_0_0.dto.ProductSearchResultDTO;
import com.github.chenzm77.search.app.service.SearchApplicationService;
import com.github.chenzm77.search.trigger.context.RpcUserContext;
import org.apache.dubbo.config.annotation.DubboService;
import com.github.chenzm77.search.trigger.Application;

import jakarta.annotation.Resource;

@DubboService(version = Application.SERVICE_VERSION)
public class SearchServiceRpc implements ISearchService {

    @Resource
    private SearchApplicationService searchApplicationService;

    @Resource
    private RpcUserContext rpcUserContext;

    @Override
    public ProductSearchResultDTO searchProducts(ProductSearchRequestDTO request) {
        return searchApplicationService.searchProducts(request, rpcUserContext.getUserId());
    }
}
