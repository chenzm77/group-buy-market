package com.github.chenzm77.search.domain.service.impl;

import com.github.chenzm77.search.domain.index.model.aggregate.SpuIndexDoc;
import com.github.chenzm77.search.domain.index.repository.SpuIndexRepository;
import com.github.chenzm77.search.domain.product.acl.GoodsProvider;
import com.github.chenzm77.search.domain.product.model.vo.ProductDetailVO;
import com.github.chenzm77.search.domain.service.SearchDomainService;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

@Service
public class SearchDomainServiceImpl implements SearchDomainService {

    @Resource
    private SpuIndexRepository spuIndexRepository;

    @Resource
    private GoodsProvider goodsProvider;

    @Override
    public SpuIndexRepository.SearchResult search(String keyword, String queryType, Integer page) {
        return spuIndexRepository.search(keyword, queryType, page);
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
        ProductDetailVO detail = goodsProvider.getProductDetail(spuId);
        if (detail == null || detail.getStatus() == null || detail.getStatus() != 1) {
            spuIndexRepository.delete(spuId);
            return;
        }
        Long minPrice = calculateMinPrice(detail.getSkus());
        Long activityMinPrice = calculateActivityMinPrice(detail.getActivity());
        SpuIndexDoc doc = SpuIndexDoc.builder()
                .spuId(detail.getSpuId())
                .spuName(detail.getSpuName())
                .tags(detail.getTags())
                .mainImage(detail.getMainImage())
                .minPrice(minPrice)
                .activityMinPrice(activityMinPrice)
                .sortPrice(calculateSortPrice(minPrice, activityMinPrice))
                .sales(detail.getSales())
                .activityStatus(detail.getActivity() != null && isActivityEffective(detail.getActivity()) ? 1 : 0)
                .createTime(detail.getCreateTime() != null ? detail.getCreateTime()
                        : Instant.now().getEpochSecond())
                .build();
        spuIndexRepository.save(doc);
    }

    @Override
    public void deleteSpuIndex(Long spuId) {
        spuIndexRepository.delete(spuId);
    }

    private Long calculateMinPrice(List<ProductDetailVO.SkuBrief> skus) {
        if (skus == null || skus.isEmpty()) {
            return null;
        }
        return skus.stream()
                .filter(s -> s.getStatus() != null && s.getStatus() == 1)
                .map(ProductDetailVO.SkuBrief::getPrice)
                .min(Comparator.naturalOrder())
                .orElse(null);
    }

    private Long calculateActivityMinPrice(ProductDetailVO.ActivityBrief activity) {
        if (activity == null || !isActivityEffective(activity)
                || activity.getItems() == null || activity.getItems().isEmpty()) {
            return null;
        }
        return activity.getItems().stream()
                .map(ProductDetailVO.ActivityItemBrief::getSeckillPrice)
                .min(Comparator.naturalOrder())
                .orElse(null);
    }

    private Long calculateSortPrice(Long minPrice, Long activityMinPrice) {
        if (minPrice == null) {
            return activityMinPrice;
        }
        if (activityMinPrice == null) {
            return minPrice;
        }
        return Math.min(minPrice, activityMinPrice);
    }

    private boolean isActivityEffective(ProductDetailVO.ActivityBrief activity) {
        long now = Instant.now().getEpochSecond();
        return activity.getStartTime() != null && activity.getStartTime() <= now
                && activity.getEndTime() != null && activity.getEndTime() >= now;
    }
}
