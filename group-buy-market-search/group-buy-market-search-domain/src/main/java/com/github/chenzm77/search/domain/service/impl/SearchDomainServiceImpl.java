package com.github.chenzm77.search.domain.service.impl;

import java.util.concurrent.CompletableFuture;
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
    public CompletableFuture<SpuIndexRepository.SearchResult> searchAsync(String keyword, String queryType, Integer page, long queryTime) {
        log.debug("event=search.query page={} keywordProvided={}", page, keyword != null && !keyword.isBlank());
        return spuIndexRepository.searchAsync(keyword, queryType, page, queryTime);
    }

    @Override
    public void rebuildSpuIndex(Long spuId, ProductIndexVO snapshot) {
        if (snapshot == null || snapshot.getStatus() == null || snapshot.getStatus() != 1) {
            spuIndexRepository.delete(spuId);
            log.info("event=search.index.removed spuId={} reason=missing_or_inactive", spuId);
            return;
        }
        spuIndexRepository.upsertProduct(toDocument(snapshot));
        log.info("event=search.index.rebuilt spuId={}", spuId);
    }

    @Override
    public void restoreMissingSales(ProductIndexVO snapshot, long sales, long version) {
        // 下架商品不因销量消息重新上架。重新上架时由商品快照带回累计销量。
        if (snapshot == null || !Integer.valueOf(1).equals(snapshot.getStatus())) return;
        SpuIndexDoc initial = toDocument(snapshot);
        if (version > initial.getProjectionVersion()) {
            initial.setSales(sales);
            initial.setProjectionVersion(version);
        }
        spuIndexRepository.upsertSales(initial);
    }

    private SpuIndexDoc toDocument(ProductIndexVO snapshot) {
        Long minPrice = calculateMinPrice(snapshot.getSkuPrices());
        ProductIndexVO.SalesIndex sales = snapshot.getSales();
        return SpuIndexDoc.builder()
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
