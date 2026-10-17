package com.github.chenzm77.search.domain.service.impl;

import com.github.chenzm77.search.domain.index.model.aggregate.SpuIndexDoc;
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
    public SpuIndexRepository.SearchResult search(String keyword, String queryType, Integer page) {
        log.debug("event=search.query page={} keywordProvided={}", page, keyword != null && !keyword.isBlank());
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
        // v2.1：改用 goods 专用索引快照（不依赖 groupbuy/marketing/inventory）
        ProductIndexVO detail = goodsProvider.getProductIndexSnapshot(spuId);
        if (detail == null || detail.getStatus() == null || detail.getStatus() != 1) {
            spuIndexRepository.delete(spuId);
            log.info("event=search.index.removed spuId={} reason=missing_or_inactive", spuId);
            return;
        }
        Long minPrice = calculateMinPrice(detail.getSkuPrices());
        boolean activityActive = isActivityActive(detail.getActivity());
        Long activityMinPrice = activityActive ? calculateActivityMinPrice(detail.getActivity()) : null;
        Long publicSortPrice = calculateSortPrice(minPrice, activityMinPrice);
        ProductIndexVO.SalesIndex sales = detail.getSales();
        SpuIndexDoc doc = SpuIndexDoc.builder()
                .spuId(detail.getSpuId())
                .spuName(detail.getName())
                .tags(detail.getTags())
                .mainImage(detail.getMainImage())
                .minPrice(minPrice)
                .activityMinPrice(activityMinPrice)
                .publicSortPrice(publicSortPrice)
                .sortPrice(publicSortPrice)
                .activityId(detail.getActivity() == null ? null : detail.getActivity().getActivityId())
                .startTime(detail.getActivity() == null ? null : detail.getActivity().getStartTime())
                .endTime(detail.getActivity() == null ? null : detail.getActivity().getEndTime())
                .activityStatus(activityActive ? 1 : 0)
                .effective(sales == null ? 0L : sales.getEffective())
                .refunded(sales == null ? 0L : sales.getRefunded())
                .net(sales == null ? 0L : sales.getNet())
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
    public void updateSalesProjection(Long spuId, Long effective, Long refunded, Long net, Long version) {
        SpuIndexDoc current = spuIndexRepository.findById(spuId);
        if (current == null) {
            log.warn("event=search.sales.index_missing spuId={} action=rebuild", spuId);
            // 文档不存在 → 触发一次快照 rebuild（配置 rebuild 与销量局部 update 分离）
            rebuildSpuIndex(spuId);
            return;
        }
        Long curVersion = current.getProjectionVersion();
        if (curVersion != null && version != null && version <= curVersion) {
            log.debug("event=search.sales.ignored spuId={} incomingVersion={} currentVersion={}", spuId, version, curVersion);
            return; // 旧版本直接忽略
        }
        current.setEffective(effective);
        current.setRefunded(refunded);
        current.setNet(net);
        current.setProjectionVersion(version);
        current.setSales(effective);
        spuIndexRepository.save(current);
        log.debug("event=search.sales.updated spuId={} projectionVersion={}", spuId, version);
    }

    private Long calculateMinPrice(List<ProductIndexVO.SkuPrice> skus) {
        if (skus == null || skus.isEmpty()) {
            return null;
        }
        return skus.stream()
                .filter(s -> s.getStatus() != null && s.getStatus() == 1)
                .map(ProductIndexVO.SkuPrice::getPrice)
                .min(Comparator.naturalOrder())
                .orElse(null);
    }

    private Long calculateActivityMinPrice(ProductIndexVO.ActivityIndex activity) {
        if (activity == null || activity.getItems() == null || activity.getItems().isEmpty()) {
            return null;
        }
        return activity.getItems().stream()
                .map(ProductIndexVO.ActivityItemIndex::getActivityPrice)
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

    /** 活动时效：配置 status=启用(1) 且 start<=now<end */
    private boolean isActivityActive(ProductIndexVO.ActivityIndex activity) {
        if (activity == null) {
            return false;
        }
        if (activity.getStatus() == null || activity.getStatus() != 1) {
            return false;
        }
        long now = Instant.now().getEpochSecond();
        return activity.getStartTime() != null && activity.getStartTime() <= now
                && activity.getEndTime() != null && activity.getEndTime() > now;
    }
}
