package com.github.chenzm77.search.domain.service;

import com.github.chenzm77.search.domain.index.repository.SpuIndexRepository;

public interface SearchDomainService {

    SpuIndexRepository.SearchResult search(String keyword, String queryType, Integer page);

    void handleProductChanged(Long spuId, String changeType);

    void rebuildSpuIndex(Long spuId);

    void deleteSpuIndex(Long spuId);
}
