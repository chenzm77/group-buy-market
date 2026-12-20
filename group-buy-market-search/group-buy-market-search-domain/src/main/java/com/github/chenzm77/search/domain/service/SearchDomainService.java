package com.github.chenzm77.search.domain.service;

import java.util.concurrent.CompletableFuture;
import com.github.chenzm77.search.domain.index.repository.SpuIndexRepository;
import com.github.chenzm77.search.domain.product.model.vo.ProductIndexVO;

public interface SearchDomainService {

    CompletableFuture<SpuIndexRepository.SearchResult> searchAsync(String keyword, String queryType, Integer page, long queryTime);

    void rebuildSpuIndex(Long spuId, ProductIndexVO snapshot);

    void restoreMissingSales(ProductIndexVO snapshot, long sales, long version);

    void deleteSpuIndex(Long spuId);

    /** 仅在投影版本更新时写入销量，索引文档不存在时返回 false。 */
    boolean updateSalesIfPresent(Long spuId, Long cumulativeSales, Long version);
}
