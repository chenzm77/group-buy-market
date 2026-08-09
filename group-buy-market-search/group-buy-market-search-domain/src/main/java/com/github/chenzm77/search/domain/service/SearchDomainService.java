package com.github.chenzm77.search.domain.service;

import com.github.chenzm77.search.domain.index.repository.SpuIndexRepository;

public interface SearchDomainService {

    SpuIndexRepository.SearchResult search(String keyword, String queryType, Integer page);

    void handleProductChanged(Long spuId, String changeType);

    void rebuildSpuIndex(Long spuId);

    void deleteSpuIndex(Long spuId);

    /** v2.1：销量局部更新（仅 incoming projectionVersion > current 时覆盖；文档不存在则重建） */
    void updateSalesProjection(Long spuId, Long effective, Long refunded, Long net, Long version);
}
