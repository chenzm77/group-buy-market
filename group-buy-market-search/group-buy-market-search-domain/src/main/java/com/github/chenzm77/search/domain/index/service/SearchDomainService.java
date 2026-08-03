package com.github.chenzm77.search.domain.index.service;

import com.github.chenzm77.search.domain.index.repository.SpuIndexRepository;

public interface SearchDomainService {

    SpuIndexRepository.SearchResult search(String keyword, String queryType, Integer page);

    void rebuildSpuIndex(Long spuId);

    void deleteSpuIndex(Long spuId);
}
