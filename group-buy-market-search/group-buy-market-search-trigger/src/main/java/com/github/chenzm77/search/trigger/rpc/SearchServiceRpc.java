package com.github.chenzm77.search.trigger.rpc;

import java.util.concurrent.CompletableFuture;
import com.github.chenzm77.search.api.ISearchService;
import com.github.chenzm77.search.api.dto.ProductSearchRequestDTO;
import com.github.chenzm77.search.api.dto.ProductSearchResultDTO;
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
    public CompletableFuture<ProductSearchResultDTO> searchProducts(ProductSearchRequestDTO request) {
        try {
            return searchApplicationService.searchProducts(request, rpcUserContext.getUserId());
        } catch (RuntimeException error) {
            return CompletableFuture.failedFuture(error);
        }
    }
}
