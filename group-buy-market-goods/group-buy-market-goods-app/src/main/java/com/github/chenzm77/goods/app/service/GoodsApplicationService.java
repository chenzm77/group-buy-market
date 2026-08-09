package com.github.chenzm77.goods.app.service;

import com.github.chenzm77.goods.api.dto.ActivityCommandDTO;
import com.github.chenzm77.goods.api.dto.ActivityDTO;
import com.github.chenzm77.goods.api.dto.ActivityItemCommandDTO;
import com.github.chenzm77.goods.api.dto.ActivityItemDTO;
import com.github.chenzm77.goods.api.dto.ActivityStatsDTO;
import com.github.chenzm77.goods.api.dto.ProductDetailDTO;
import com.github.chenzm77.goods.api.dto.ProductIndexSnapshotDTO;
import com.github.chenzm77.goods.api.dto.SkuCommandDTO;
import com.github.chenzm77.goods.api.dto.SkuDTO;
import com.github.chenzm77.goods.api.dto.SpecKeyDTO;
import com.github.chenzm77.goods.api.dto.SpecValueDTO;
import com.github.chenzm77.goods.api.dto.SpuCommandDTO;
import com.github.chenzm77.goods.api.dto.WaitingTeamDTO;
import com.github.chenzm77.goods.domain.event.ProductChangedEvent;
import com.github.chenzm77.goods.domain.activity.model.aggregate.Activity;
import com.github.chenzm77.goods.domain.activity.model.entity.ActivityItem;
import com.github.chenzm77.goods.domain.activity.service.ActivityDomainService;
import com.github.chenzm77.goods.domain.event.publisher.DomainEventPublisher;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.model.entity.SpecKey;
import com.github.chenzm77.goods.domain.product.model.entity.SpecValue;
import com.github.chenzm77.goods.domain.product.model.vo.GroupBuyShopDetail;
import com.github.chenzm77.goods.domain.product.model.vo.ProductIndexSnapshot;
import com.github.chenzm77.goods.domain.product.model.vo.SaleableInventoryVO;
import com.github.chenzm77.goods.domain.product.model.vo.GroupBuyTeamBrief;
import com.github.chenzm77.goods.domain.product.service.ProductDomainService;
import com.github.chenzm77.goods.domain.service.GoodsDomainService;
import com.github.chenzm77.goods.types.common.Constants;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class GoodsApplicationService {

    @Resource
    private ProductDomainService productDomainService;

    @Resource
    private ActivityDomainService activityDomainService;

    @Resource
    private DomainEventPublisher domainEventPublisher;

    @Resource
    private GoodsDomainService goodsDomainService;

    public ProductDetailDTO queryProductDetail(Long spuId) {
        GoodsDomainService.ProductDetailResult result = goodsDomainService.queryProductDetail(spuId);
        return toDetailDTO(result);
    }

    public ProductIndexSnapshotDTO queryProductIndexSnapshot(Long spuId) {
        ProductIndexSnapshot snap = goodsDomainService.queryProductIndexSnapshot(spuId);
        return ProductIndexSnapshotDTO.builder()
                .spuId(snap.getSpuId()).name(snap.getName()).tags(snap.getTags())
                .mainImage(snap.getMainImage()).status(snap.getStatus()).createTime(snap.getCreateTime())
                .skuPrices(snap.getSkuPrices() == null ? java.util.Collections.emptyList()
                        : snap.getSkuPrices().stream()
                                .map(s -> ProductIndexSnapshotDTO.SkuPriceItem.builder()
                                        .skuId(s.getSkuId()).price(s.getPrice()).status(s.getStatus()).build())
                                .collect(java.util.stream.Collectors.toList()))
                .activity(snap.getActivity() == null ? null
                        : ProductIndexSnapshotDTO.ActivitySnapshot.builder()
                                .activityId(snap.getActivity().getActivityId())
                                .status(snap.getActivity().getStatus())
                                .startTime(snap.getActivity().getStartTime())
                                .endTime(snap.getActivity().getEndTime())
                                .items(snap.getActivity().getItems() == null ? java.util.Collections.emptyList()
                                        : snap.getActivity().getItems().stream()
                                                .map(i -> ProductIndexSnapshotDTO.ActivityItemSnapshot.builder()
                                                        .skuId(i.getSkuId()).activityPrice(i.getActivityPrice()).build())
                                                .collect(java.util.stream.Collectors.toList()))
                                .build())
                .sales(snap.getSales() == null ? null
                        : ProductIndexSnapshotDTO.SalesSnapshot.builder()
                                .effective(snap.getSales().getEffective())
                                .refunded(snap.getSales().getRefunded())
                                .net(snap.getSales().getNet())
                                .version(snap.getSales().getVersion())
                                .build())
                .build();
    }

    @Transactional
    public void createSpu(SpuCommandDTO request) {
        productDomainService.createSpu(toSpu(request));
        domainEventPublisher.publish(Constants.MqTopic.GOODS_EVENT, Constants.MqTag.PRODUCT_CHANGED,
                ProductChangedEvent.builder()
                        .spuId(request.getSpuId())
                        .changeType("SPU_CREATED")
                        .build());
    }

    @Transactional
    public void updateSpu(SpuCommandDTO request) {
        productDomainService.updateSpu(toSpu(request));
        domainEventPublisher.publish(Constants.MqTopic.GOODS_EVENT, Constants.MqTag.PRODUCT_CHANGED,
                ProductChangedEvent.builder()
                        .spuId(request.getSpuId())
                        .changeType("SPU_UPDATED")
                        .build());
    }

    @Transactional
    public void deleteSpu(Long spuId) {
        productDomainService.deleteSpu(spuId);
        domainEventPublisher.publish(Constants.MqTopic.GOODS_EVENT, Constants.MqTag.PRODUCT_CHANGED,
                ProductChangedEvent.builder()
                        .spuId(spuId)
                        .changeType("SPU_DELETED")
                        .build());
    }

    @Transactional
    public void createSku(SkuCommandDTO request) {
        productDomainService.createSku(toSku(request));
        domainEventPublisher.publish(Constants.MqTopic.GOODS_EVENT, Constants.MqTag.PRODUCT_CHANGED,
                ProductChangedEvent.builder()
                        .spuId(request.getSpuId())
                        .changeType("SKU_CREATED")
                        .build());
    }

    @Transactional
    public void updateSku(SkuCommandDTO request) {
        productDomainService.updateSku(toSku(request));
        domainEventPublisher.publish(Constants.MqTopic.GOODS_EVENT, Constants.MqTag.PRODUCT_CHANGED,
                ProductChangedEvent.builder()
                        .spuId(request.getSpuId())
                        .changeType("SKU_UPDATED")
                        .build());
    }

    @Transactional
    public void deleteSku(Long skuId, Long spuId) {
        productDomainService.deleteSku(skuId);
        domainEventPublisher.publish(Constants.MqTopic.GOODS_EVENT, Constants.MqTag.PRODUCT_CHANGED,
                ProductChangedEvent.builder()
                        .spuId(spuId)
                        .changeType("SKU_DELETED")
                        .build());
    }

    @Transactional
    public void createActivity(ActivityCommandDTO request) {
        activityDomainService.createActivity(toActivity(request));
        domainEventPublisher.publish(Constants.MqTopic.GOODS_EVENT, Constants.MqTag.PRODUCT_CHANGED,
                ProductChangedEvent.builder()
                        .spuId(request.getSpuId())
                        .changeType("ACTIVITY_CREATED")
                        .build());
    }

    @Transactional
    public void updateActivity(ActivityCommandDTO request) {
        activityDomainService.updateActivity(toActivity(request));
        domainEventPublisher.publish(Constants.MqTopic.GOODS_EVENT, Constants.MqTag.PRODUCT_CHANGED,
                ProductChangedEvent.builder()
                        .spuId(request.getSpuId())
                        .changeType("ACTIVITY_UPDATED")
                        .build());
    }

    @Transactional
    public void deleteActivity(Long activityId, Long spuId) {
        activityDomainService.deleteActivity(activityId);
        domainEventPublisher.publish(Constants.MqTopic.GOODS_EVENT, Constants.MqTag.PRODUCT_CHANGED,
                ProductChangedEvent.builder()
                        .spuId(spuId)
                        .changeType("ACTIVITY_DELETED")
                        .build());
    }

    @Transactional
    public void createActivityItem(ActivityItemCommandDTO request) {
        activityDomainService.createActivityItem(toActivityItem(request));
        domainEventPublisher.publish(Constants.MqTopic.GOODS_EVENT, Constants.MqTag.PRODUCT_CHANGED,
                ProductChangedEvent.builder()
                        .spuId(request.getSpuId())
                        .changeType("ACTIVITY_ITEM_CREATED")
                        .build());
    }

    @Transactional
    public void updateActivityItem(ActivityItemCommandDTO request) {
        activityDomainService.updateActivityItem(toActivityItem(request));
        domainEventPublisher.publish(Constants.MqTopic.GOODS_EVENT, Constants.MqTag.PRODUCT_CHANGED,
                ProductChangedEvent.builder()
                        .spuId(request.getSpuId())
                        .changeType("ACTIVITY_ITEM_UPDATED")
                        .build());
    }

    @Transactional
    public void deleteActivityItem(Long activityItemId, Long spuId) {
        activityDomainService.deleteActivityItem(activityItemId);
        domainEventPublisher.publish(Constants.MqTopic.GOODS_EVENT, Constants.MqTag.PRODUCT_CHANGED,
                ProductChangedEvent.builder()
                        .spuId(spuId)
                        .changeType("ACTIVITY_ITEM_DELETED")
                        .build());
    }

    private Spu toSpu(SpuCommandDTO request) {
        return Spu.builder()
                .id(request.getSpuId())
                .name(request.getSpuName())
                .description(request.getDescription())
                .mainImage(request.getMainImage())
                .images(request.getImages())
                .tags(request.getTags())
                .sales(request.getSales())
                .status(request.getStatus())
                .specKeys(toSpecKeys(request.getSpecKeys(), request.getSpuId()))
                .build();
    }

    private List<SpecKey> toSpecKeys(List<SpecKeyDTO> specKeyDTOs, Long spuId) {
        if (specKeyDTOs == null) {
            return Collections.emptyList();
        }
        return specKeyDTOs.stream()
                .map(dto -> SpecKey.builder()
                        .spuId(spuId)
                        .specName(dto.getSpecName())
                        .imageEnabled(dto.getImageEnabled())
                        .sortOrder(dto.getSortOrder())
                        .values(toSpecValues(dto.getValues(), spuId, dto.getSpecKeyId()))
                        .build())
                .collect(Collectors.toList());
    }

    private List<SpecValue> toSpecValues(List<SpecValueDTO> specValueDTOs, Long spuId, Long specKeyId) {
        if (specValueDTOs == null) {
            return Collections.emptyList();
        }
        return specValueDTOs.stream()
                .map(dto -> SpecValue.builder()
                        .spuId(spuId)
                        .specKeyId(specKeyId)
                        .specValue(dto.getSpecValue())
                        .image(dto.getImage())
                        .sortOrder(dto.getSortOrder())
                        .build())
                .collect(Collectors.toList());
    }

    private Sku toSku(SkuCommandDTO request) {
        return Sku.builder()
                .id(request.getSkuId())
                .spuId(request.getSpuId())
                .specJson(request.getSpecJson())
                .price(request.getPrice())
                .image(request.getImage())
                .status(request.getStatus())
                .build();
    }

    private Activity toActivity(ActivityCommandDTO request) {
        return Activity.builder()
                .id(request.getActivityId())
                .spuId(request.getSpuId())
                .name(request.getName())
                .startTime(request.getStartTime())
                .endTime(request.getEndTime())
                .groupSize(request.getGroupSize())
                .status(request.getStatus())
                .items(toActivityItems(request.getItems()))
                .build();
    }

    private List<ActivityItem> toActivityItems(List<ActivityItemCommandDTO> items) {
        if (items == null) {
            return Collections.emptyList();
        }
        return items.stream().map(this::toActivityItem).collect(Collectors.toList());
    }

    private ActivityItem toActivityItem(ActivityItemCommandDTO request) {
        return ActivityItem.builder()
                .id(request.getActivityItemId())
                .activityId(request.getActivityId())
                .skuId(request.getSkuId())
                .seckillPrice(request.getSeckillPrice())
                .perUserLimit(request.getPerUserLimit())
                .build();
    }

    private ProductDetailDTO toDetailDTO(GoodsDomainService.ProductDetailResult result) {
        Spu spu = result.getSpu();
        Activity activity = result.getActivity();
        GroupBuyShopDetail groupBuyDetail = result.getGroupBuyDetail();
        Map<Long, SaleableInventoryVO> stockMap = result.getStockMap();
        return ProductDetailDTO.builder()
                .spuId(spu.getId())
                .spuName(spu.getName())
                .description(spu.getDescription())
                .mainImage(spu.getMainImage())
                .images(spu.getImages())
                .tags(spu.getTags())
                .sales(spu.getSales())
                .status(spu.getStatus())
                .specKeys(toSpecKeyDTOs(spu.getSpecKeys()))
                .skus(toSkuDTOs(spu.getSkus(), stockMap))
                .activity(toActivityDTO(activity, stockMap))
                .activityStats(toActivityStatsDTO(groupBuyDetail))
                .topWaitingTeams(toWaitingTeamDTOs(
                        groupBuyDetail == null ? null : groupBuyDetail.getTopWaitingTeams()))
                .inventoryAvailable(result.isInventoryAvailable())
                .groupbuyStatsAvailable(groupBuyDetail != null)
                .couponInfoAvailable(false)
                .build();
    }

    private ActivityStatsDTO toActivityStatsDTO(GroupBuyShopDetail detail) {
        if (detail == null) {
            return null;
        }
        return ActivityStatsDTO.builder()
                .activityId(detail.getActivityId())
                .spuId(detail.getSpuId())
                .successTeamCount(detail.getSuccessTeamCount())
                .activeTeamCount(detail.getActiveTeamCount())
                .successMemberCount(detail.getSuccessMemberCount())
                .joinedMemberCount(detail.getJoinedMemberCount())
                .build();
    }

    private List<WaitingTeamDTO> toWaitingTeamDTOs(List<GroupBuyTeamBrief> teams) {
        if (teams == null) {
            return Collections.emptyList();
        }
        return teams.stream()
                .map(t -> WaitingTeamDTO.builder()
                        .teamId(t.getTeamId())
                        .activityId(t.getActivityId())
                        .skuId(t.getSkuId())
                        .leaderUserId(t.getLeaderUserId())
                        .targetCount(t.getTargetCount())
                        .lockedCount(t.getLockedCount())
                        .paidCount(t.getPaidCount())
                        .remainingCount(t.getRemainingCount())
                        .status(t.getStatus())
                        .expireTime(t.getExpireTime())
                        .build())
                .collect(Collectors.toList());
    }

    private List<SpecKeyDTO> toSpecKeyDTOs(List<SpecKey> specKeys) {
        if (specKeys == null) {
            return Collections.emptyList();
        }
        return specKeys.stream()
                .map(specKey -> SpecKeyDTO.builder()
                        .specKeyId(specKey.getId())
                        .specName(specKey.getSpecName())
                        .imageEnabled(specKey.getImageEnabled())
                        .sortOrder(specKey.getSortOrder())
                        .values(toSpecValueDTOs(specKey.getValues()))
                        .build())
                .collect(Collectors.toList());
    }

    private List<SpecValueDTO> toSpecValueDTOs(List<SpecValue> values) {
        if (values == null) {
            return Collections.emptyList();
        }
        return values.stream()
                .map(value -> SpecValueDTO.builder()
                        .specValueId(value.getId())
                        .specValue(value.getSpecValue())
                        .image(value.getImage())
                        .sortOrder(value.getSortOrder())
                        .build())
                .collect(Collectors.toList());
    }

    private List<SkuDTO> toSkuDTOs(List<Sku> skus, Map<Long, SaleableInventoryVO> stockMap) {
        if (skus == null) {
            return Collections.emptyList();
        }
        return skus.stream()
                .map(sku -> {
                    SaleableInventoryVO st = stockMap == null ? null : stockMap.get(sku.getId());
                    Integer available = st == null ? null : st.getAvailableStock();
                    return SkuDTO.builder()
                            .skuId(sku.getId())
                            .specJson(sku.getSpecJson())
                            .price(sku.getPrice())
                            .image(sku.getImage())
                            .status(sku.getStatus())
                            .availableStock(available)
                            .stockStatus(available != null && available > 0 ? "IN_STOCK" : "SOLD_OUT")
                            .build();
                })
                .collect(Collectors.toList());
    }

    private ActivityDTO toActivityDTO(Activity activity, Map<Long, SaleableInventoryVO> stockMap) {
        if (activity == null) {
            return null;
        }
        return ActivityDTO.builder()
                .activityId(activity.getId())
                .name(activity.getName())
                .startTime(activity.getStartTime())
                .endTime(activity.getEndTime())
                .groupSize(activity.getGroupSize())
                .status(activity.getStatus())
                .items(toActivityItemDTOs(activity.getItems(), stockMap))
                .build();
    }

    private List<ActivityItemDTO> toActivityItemDTOs(List<ActivityItem> items, Map<Long, SaleableInventoryVO> stockMap) {
        if (items == null) {
            return Collections.emptyList();
        }
        return items.stream()
                .map(item -> {
                    SaleableInventoryVO st = stockMap == null ? null : stockMap.get(item.getSkuId());
                    Integer quota = st == null ? null : st.getAvailableQuota();
                    return ActivityItemDTO.builder()
                            .activityItemId(item.getId())
                            .skuId(item.getSkuId())
                            .seckillPrice(item.getSeckillPrice())
                            .perUserLimit(item.getPerUserLimit())
                            .availableQuota(quota)
                            .quotaStatus(quota != null && quota > 0 ? "AVAILABLE" : "EXHAUSTED")
                            .build();
                })
                .collect(Collectors.toList());
    }
}
