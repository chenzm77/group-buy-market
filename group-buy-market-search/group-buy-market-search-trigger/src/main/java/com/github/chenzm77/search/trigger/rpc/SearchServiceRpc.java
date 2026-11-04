package com.github.chenzm77.search.trigger.rpc;

import com.github.chenzm77.search.api.ISearchService;
import com.github.chenzm77.search.api.dto.ProductSearchRequestDTO;
import com.github.chenzm77.search.api.dto.ProductSearchResultDTO;
import com.github.chenzm77.search.app.service.SearchApplicationService;
import com.github.chenzm77.search.trigger.context.RpcUserContext;
import jakarta.annotation.Resource;
import org.apache.dubbo.config.annotation.DubboService;

@DubboService(version = "1.0.0")
public class SearchServiceRpc implements ISearchService {

    @Resource
    private SearchApplicationService searchApplicationService;

    @Resource
    private RpcUserContext rpcUserContext;

    @Override
    public ProductSearchResultDTO searchProducts(ProductSearchRequestDTO request) {
        return SearchRpcAssembler.toResponse(
                searchApplicationService.searchProducts(SearchRpcAssembler.toQuery(request), rpcUserContext.getUserId()));
    }
}
