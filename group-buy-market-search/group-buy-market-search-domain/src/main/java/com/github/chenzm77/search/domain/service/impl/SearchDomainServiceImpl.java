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
        if (snapshot == null || !spuId.equals(snapshot.getSpuId())) {
            throw new IllegalStateException("商品快照缺失或不匹配 spuId=" + spuId);
        }
        spuIndexRepository.upsertProduct(toDocument(snapshot));
        log.debug("event=search.index.processed spuId={} productVersion={}", spuId, snapshot.getProductVersion());
    }

    @Override
    public void restoreMissingSales(ProductIndexVO snapshot, long sales, long version) {
        // 缺档时也保留下架快照。后续销量更新只改销量，不改变可见性。
        SpuIndexDoc initial = toDocument(snapshot);
        if (version > initial.getProjectionVersion()) {
            initial.setSales(sales);
            initial.setProjectionVersion(version);
        }
        spuIndexRepository.upsertSales(initial);
    }

    private SpuIndexDoc toDocument(ProductIndexVO snapshot) {
        if (snapshot == null || snapshot.getProductVersion() == null || snapshot.getStatus() == null) {
            throw new IllegalStateException("商品快照缺少版本或状态");
        }
        ProductIndexVO.SalesIndex sales = snapshot.getSales();
        var doc = SpuIndexDoc.builder()
                .spuId(snapshot.getSpuId()).productVersion(snapshot.getProductVersion())
                .projectionVersion(sales == null ? 0L : sales.getVersion())
                .sales(sales == null ? 0L : sales.getEffective())
                .status(snapshot.getStatus());
        if (snapshot.getStatus() != 1) return doc.build();

        Long minPrice = calculateMinPrice(snapshot.getSkuPrices());
        return doc
                .spuName(snapshot.getName())
                .tags(snapshot.getTags())
                .mainImage(snapshot.getMainImage())
                .minPrice(minPrice)
                .pricePeriods(PricePeriod.fromSchedule(minPrice, snapshot.getActivities()))
                .createTime(snapshot.getCreateTime() != null ? snapshot.getCreateTime()
                        : Instant.now().getEpochSecond())
                .build();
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
