package com.github.chenzm77.search.api.v1_0_0;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.common.gateway.GatewayApi;
import com.github.chenzm77.common.gateway.GatewayAccess;
import com.github.chenzm77.common.gateway.GatewayHttpMethod;

import com.github.chenzm77.search.api.v1_0_0.dto.ProductSearchRequestDTO;
import com.github.chenzm77.search.api.v1_0_0.dto.ProductSearchResultDTO;

public interface ISearchService {

    String VERSION = "1.0.0";
    @GatewayApi(path = "/api/search/products", method = GatewayHttpMethod.GET, access = GatewayAccess.PUBLIC)
    ProductSearchResultDTO searchProducts(ProductSearchRequestDTO request) throws AppException;
}
