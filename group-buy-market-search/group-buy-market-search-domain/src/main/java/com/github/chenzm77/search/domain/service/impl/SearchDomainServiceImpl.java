package com.github.chenzm77.search.domain.service.impl;

import com.github.chenzm77.search.domain.index.model.aggregate.SpuIndexDoc;
import com.github.chenzm77.search.domain.index.model.aggregate.PricePeriod;
import com.github.chenzm77.search.domain.index.repository.SpuIndexRepository;
import com.github.chenzm77.search.domain.product.acl.GoodsProvider;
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

    @Resource
    private GoodsProvider goodsProvider;

    @Override
    public SpuIndexRepository.SearchResult search(String keyword, String queryType, Integer page, long queryTime) {
        log.debug("event=search.query page={} keywordProvided={}", page, keyword != null && !keyword.isBlank());
        return spuIndexRepository.search(keyword, queryType, page, queryTime);
    }

    @Override
    public void handleProductChanged(Long spuId, String changeType) {
        if ("SPU_DELETED".equals(changeType)) {
            deleteSpuIndex(spuId);
        } else {
            rebuildSpuIndex(spuId);
        }
    }

    @Override
    public void rebuildSpuIndex(Long spuId) {
        // v2.1：改用 goods 专用索引快照（不依赖 groupbuy/marketing/inventory）
        ProductIndexVO detail = goodsProvider.getProductIndexSnapshot(spuId);
        if (detail == null || detail.getStatus() == null || detail.getStatus() != 1) {
            spuIndexRepository.delete(spuId);
            log.info("event=search.index.removed spuId={} reason=missing_or_inactive", spuId);
            return;
        }
        Long minPrice = calculateMinPrice(detail.getSkuPrices());
        ProductIndexVO.SalesIndex sales = detail.getSales();
        SpuIndexDoc doc = SpuIndexDoc.builder()
                .spuId(detail.getSpuId())
                .spuName(detail.getName())
                .tags(detail.getTags())
                .mainImage(detail.getMainImage())
                .minPrice(minPrice)
                .pricePeriods(PricePeriod.fromSchedule(minPrice, detail.getActivities()))
                .projectionVersion(sales == null ? 0L : sales.getVersion())
                .sales(sales == null ? 0L : sales.getEffective())
                .status(detail.getStatus())
                .createTime(detail.getCreateTime() != null ? detail.getCreateTime()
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
    public void updateSalesProjection(Long spuId, Long cumulativeSales, Long version) {
        if (!spuIndexRepository.updateSalesIfPresent(spuId, cumulativeSales, version)) {
            rebuildSpuIndex(spuId);
        }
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
