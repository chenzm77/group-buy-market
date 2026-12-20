package com.github.chenzm77.search.api;

import java.util.concurrent.CompletableFuture;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.common.gateway.GatewayApi;
import com.github.chenzm77.common.gateway.GatewayAccess;
import com.github.chenzm77.common.gateway.GatewayHttpMethod;

import com.github.chenzm77.search.api.dto.ProductSearchRequestDTO;
import com.github.chenzm77.search.api.dto.ProductSearchResultDTO;

public interface ISearchService {

    @GatewayApi(path = "/api/search/products", method = GatewayHttpMethod.GET, access = GatewayAccess.PUBLIC)
    CompletableFuture<ProductSearchResultDTO> searchProducts(ProductSearchRequestDTO request) throws AppException;
}
