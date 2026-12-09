package com.github.chenzm77.search.domain.service.impl;

import com.github.chenzm77.search.domain.index.model.aggregate.PricePeriod;
import com.github.chenzm77.search.domain.index.model.aggregate.SpuIndexDoc;
import com.github.chenzm77.search.domain.index.repository.SpuIndexRepository;
import com.github.chenzm77.search.domain.product.model.vo.ProductIndexVO;
import com.github.chenzm77.search.domain.service.SearchDomainService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

@Slf4j
@Service
public class SearchDomainServiceImpl implements SearchDomainService {

    @Resource
    private SpuIndexRepository spuIndexRepository;

    @Override
    public SpuIndexRepository.SearchResult search(String keyword, String queryType, Integer page, long queryTime) {
        log.debug("event=search.query page={} keywordProvided={}", page, keyword != null && !keyword.isBlank());
        return spuIndexRepository.search(keyword, queryType, page, queryTime);
    }

    @Override
    public void rebuildSpuIndex(Long spuId, ProductIndexVO snapshot) {
        if (snapshot == null || snapshot.getStatus() == null || snapshot.getStatus() != 1) {
            spuIndexRepository.delete(spuId);
            log.info("event=search.index.removed spuId={} reason=missing_or_inactive", spuId);
            return;
        }
        Long minPrice = calculateMinPrice(snapshot.getSkuPrices());
        ProductIndexVO.SalesIndex sales = snapshot.getSales();
        SpuIndexDoc doc = SpuIndexDoc.builder()
                .spuId(snapshot.getSpuId())
                .spuName(snapshot.getName())
                .tags(snapshot.getTags())
                .mainImage(snapshot.getMainImage())
                .minPrice(minPrice)
                .pricePeriods(PricePeriod.fromSchedule(minPrice, snapshot.getActivities()))
                .projectionVersion(sales == null ? 0L : sales.getVersion())
                .sales(sales == null ? 0L : sales.getEffective())
                .status(snapshot.getStatus())
                .createTime(snapshot.getCreateTime() != null ? snapshot.getCreateTime()
                        : Instant.now().getEpochSecond())
                .build();
        spuIndexRepository.save(doc);
        log.info("event=search.index.rebuilt spuId={}", spuId);
    }

    @Override
    public void deleteSpuIndex(Long spuId) {
        spuIndexRepository.delete(spuId);
        log.info("event=search.index.deleted spuId={}", spuId);
    }

    @Override
    public boolean updateSalesIfPresent(Long spuId, Long cumulativeSales, Long version) {
        return spuIndexRepository.updateSalesIfPresent(spuId, cumulativeSales, version);
    }

    private Long calculateMinPrice(List<ProductIndexVO.SkuPrice> skus) {
        if (skus == null || skus.isEmpty()) {
            return null;
        }
        return skus.stream()
                .filter(s -> s.getStatus() != null && s.getStatus() == 1)
                .map(ProductIndexVO.SkuPrice::getPrice)
                .filter(price -> price != null && price > 0)
                .min(Comparator.naturalOrder())
                .orElse(null);
    }
}
