package com.github.chenzm77.search.domain.index.service.impl;

import com.github.chenzm77.search.domain.index.repository.SpuIndexRepository;
import com.github.chenzm77.search.domain.index.service.SearchDomainService;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;

@Service
public class SearchDomainServiceImpl implements SearchDomainService {

    @Resource
    private SpuIndexRepository spuIndexRepository;

    @Override
    public SpuIndexRepository.SearchResult search(String keyword, String queryType, Integer page) {
        return spuIndexRepository.search(keyword, queryType, page);
    }

    @Override
    public void rebuildSpuIndex(Long spuId) {
        // 由 SearchApplicationService 协调 GoodsProvider + SpuIndexRepository
        throw new UnsupportedOperationException("Use SearchApplicationService.rebuildSpuIndex");
    }

    @Override
    public void deleteSpuIndex(Long spuId) {
        spuIndexRepository.delete(spuId);
    }
}
