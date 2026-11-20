package com.github.chenzm77.goods.app.service;

import com.github.chenzm77.goods.api.v1_0_0.dto.ActivityCommandDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.ActivityDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.ActivityItemCommandDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.ActivityItemDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.ActivityStatsDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.CouponInfoDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.CreateSkuCommandDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.CreateSpuCommandDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.IdCommandDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.ProductDetailDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.ProductDetailRequestDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.ProductIndexSnapshotDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.ProductIndexSnapshotRequestDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.ReplaceSpuSpecsCommandDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.SkuDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.SkuSpecDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.SpecKeyDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.SpecKeyDefinitionDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.SpecValueDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.SpecValueDefinitionDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.UpdateSkuCommandDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.UpdateSpuCommandDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.WaitingTeamDTO;
import com.github.chenzm77.goods.app.integration.outbound.event.ProductChangedEvent;
import com.github.chenzm77.goods.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.goods.domain.activity.model.aggregate.Activity;
import com.github.chenzm77.goods.domain.activity.model.entity.ActivityItem;
import com.github.chenzm77.goods.domain.activity.service.ActivityDomainService;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.model.entity.SpecKey;
import com.github.chenzm77.goods.domain.product.model.entity.SpecValue;
import com.github.chenzm77.goods.domain.product.model.vo.AvailableCouponInfo;
import com.github.chenzm77.goods.domain.product.model.vo.GroupBuyShopDetail;
import com.github.chenzm77.goods.domain.product.model.vo.GroupBuyTeamBrief;
import com.github.chenzm77.goods.domain.product.model.vo.ProductIndexSnapshot;
import com.github.chenzm77.goods.domain.product.model.vo.SaleableInventoryVO;
import com.github.chenzm77.goods.domain.product.service.ProductDomainService;
import com.github.chenzm77.goods.domain.service.GoodsDomainService;
import com.github.chenzm77.goods.types.common.Constants;
import io.opentelemetry.context.Context;
import jakarta.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
public class GoodsApplicationService {

    @Resource
    private ProductDomainService productDomainService;

    @Resource
    private ActivityDomainService activityDomainService;

    @Resource
    private IntegrationMessagePublisher integrationMessagePublisher;

    @Resource
    private GoodsDomainService goodsDomainService;

    public CompletableFuture<ProductDetailDTO> queryProductDetailAsync(Long userId, ProductDetailRequestDTO request) {
        Context requestContext = Context.current();
        return goodsDomainService.queryProductDetailAsync(userId, request.getSpuId())
                .thenApply(requestContext.wrapFunction(result -> {
                    log.debug("event=goods.detail.queried spuId={} userId={}", request.getSpuId(), userId);
                    return toDetailDTO(result);
                }));
    }

    public ProductIndexSnapshotDTO queryProductIndexSnapshot(ProductIndexSnapshotRequestDTO request) {
        Long spuId = request.getSpuId();
        ProductIndexSnapshot snap = goodsDomainService.queryProductIndexSnapshot(spuId);
        log.debug("event=goods.index_snapshot.queried spuId={}", spuId);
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
    public Long createSpu(CreateSpuCommandDTO request) {
        Long spuId = productDomainService.createSpu(toCreateSpu(request));
        publishProductChanged(spuId, "SPU_CREATED");
        return spuId;
    }

    @Transactional
    public void updateSpu(UpdateSpuCommandDTO request) {
        productDomainService.updateSpu(toUpdateSpu(request));
        publishProductChanged(request.getSpuId(), "SPU_UPDATED");
    }

    @Transactional
    public void replaceSpuSpecs(ReplaceSpuSpecsCommandDTO request) {
        productDomainService.replaceSpuSpecs(request.getSpuId(), toSpecKeys(request.getSpecKeys()));
        publishProductChanged(request.getSpuId(), "SPU_SPECS_REPLACED");
    }

    @Transactional
    public void deleteSpu(IdCommandDTO request) {
        Long spuId = request.getId();
        productDomainService.deleteSpu(spuId);
        publishProductChanged(spuId, "SPU_DELETED");
    }

    @Transactional
    public Long createSku(CreateSkuCommandDTO request) {
        Long skuId = productDomainService.createSku(toCreateSku(request), request.getSpecValueIds());
        publishProductChanged(request.getSpuId(), "SKU_CREATED");
        return skuId;
    }

    @Transactional
    public void updateSku(UpdateSkuCommandDTO request) {
        productDomainService.updateSku(toUpdateSku(request));
        publishProductChanged(request.getSpuId(), "SKU_UPDATED");
    }

    @Transactional
    public void deleteSku(IdCommandDTO request) {
        Long skuId = request.getId();
        Long spuId = request.getSpuId();
        productDomainService.deleteSku(skuId);
        publishProductChanged(spuId, "SKU_DELETED");
    }

    @Transactional
    public void createActivity(ActivityCommandDTO request) {
        activityDomainService.createActivity(toActivity(request));
        publishProductChanged(request.getSpuId(), "ACTIVITY_CREATED");
    }

    @Transactional
    public void updateActivity(ActivityCommandDTO request) {
        activityDomainService.updateActivity(toActivity(request));
        publishProductChanged(request.getSpuId(), "ACTIVITY_UPDATED");
    }

    @Transactional
    public void deleteActivity(IdCommandDTO request) {
        Long activityId = request.getId();
        Long spuId = request.getSpuId();
        activityDomainService.deleteActivity(activityId);
        publishProductChanged(spuId, "ACTIVITY_DELETED");
    }

    @Transactional
    public void createActivityItem(ActivityItemCommandDTO request) {
        activityDomainService.createActivityItem(toActivityItem(request));
        publishProductChanged(request.getSpuId(), "ACTIVITY_ITEM_CREATED");
    }

    @Transactional
    public void updateActivityItem(ActivityItemCommandDTO request) {
        activityDomainService.updateActivityItem(toActivityItem(request));
        publishProductChanged(request.getSpuId(), "ACTIVITY_ITEM_UPDATED");
    }

    @Transactional
    public void deleteActivityItem(ActivityItemCommandDTO request) {
        activityDomainService.deleteActivityItem(request.getActivityId(), request.getSkuId());
        publishProductChanged(request.getSpuId(), "ACTIVITY_ITEM_DELETED");
    }

    private void publishProductChanged(Long spuId, String changeType) {
        ProductChangedEvent event = ProductChangedEvent.builder()
                .spuId(spuId)
                .changeType(changeType)
                .build();
        // 配置可被连续修改，因此不设置逻辑 dedupKey；每次真实提交都必须触发一次重建。
        integrationMessagePublisher.publish(Constants.MqTopic.GOODS_EVENT, Constants.MqTag.PRODUCT_CHANGED,
                event, String.valueOf(spuId), null, String.valueOf(spuId));
        log.info("event=goods.configuration_change.staged spuId={} changeType={}", spuId, changeType);
    }

    private Spu toCreateSpu(CreateSpuCommandDTO request) {
        return Spu.builder()
                .name(request.getSpuName())
                .mainImage(request.getMainImage())
                .carouselImages(request.getCarouselImages())
                .detailImages(request.getDetailImages())
                .tags(request.getTags())
                .specKeys(toSpecKeys(request.getSpecKeys()))
                .build();
    }

    private Spu toUpdateSpu(UpdateSpuCommandDTO request) {
        return Spu.builder()
                .id(request.getSpuId())
                .name(request.getSpuName())
                .mainImage(request.getMainImage())
                .carouselImages(request.getCarouselImages())
                .detailImages(request.getDetailImages())
                .tags(request.getTags())
                .status(request.getStatus())
                .build();
    }

    private List<SpecKey> toSpecKeys(List<SpecKeyDefinitionDTO> specKeyDTOs) {
        if (specKeyDTOs == null) {
            return Collections.emptyList();
        }
        return specKeyDTOs.stream()
                .map(dto -> SpecKey.builder()
                        .specName(dto.getSpecName())
                        .imageEnabled(dto.getImageEnabled())
                        .sortOrder(dto.getSortOrder())
                        .values(toSpecValues(dto.getValues()))
                        .build())
                .collect(Collectors.toList());
    }

    private List<SpecValue> toSpecValues(List<SpecValueDefinitionDTO> specValueDTOs) {
        if (specValueDTOs == null) {
            return Collections.emptyList();
        }
        return specValueDTOs.stream()
                .map(dto -> SpecValue.builder()
                        .specValue(dto.getSpecValue())
                        .image(dto.getImage())
                        .sortOrder(dto.getSortOrder())
                        .build())
                .collect(Collectors.toList());
    }

    private Sku toCreateSku(CreateSkuCommandDTO request) {
        return Sku.builder()
                .spuId(request.getSpuId())
                .price(request.getPrice())
                .image(request.getImage())
                .status(request.getStatus())
                .build();
    }

    private Sku toUpdateSku(UpdateSkuCommandDTO request) {
        return Sku.builder()
                .id(request.getSkuId())
                .spuId(request.getSpuId())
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
                .mainImage(spu.getMainImage())
                .carouselImages(spu.getCarouselImages())
                .detailImages(spu.getDetailImages())
                .tags(spu.getTags())
                .sales(result.getSales())
                .status(spu.getStatus())
                .specKeys(toSpecKeyDTOs(spu.getSpecKeys()))
                .skus(toSkuDTOs(spu.getSkus(), stockMap))
                .activity(toActivityDTO(activity, stockMap))
                .activityStats(toActivityStatsDTO(groupBuyDetail))
                .topWaitingTeams(toWaitingTeamDTOs(
                        groupBuyDetail == null ? null : groupBuyDetail.getTopWaitingTeams()))
                .availableCoupons(toCouponDTOs(result.getAvailableCoupons()))
                .inventoryAvailable(result.isInventoryAvailable())
                .groupbuyStatsAvailable(groupBuyDetail != null)
                .couponInfoAvailable(result.isCouponInfoAvailable())
                .build();
    }

    private List<CouponInfoDTO> toCouponDTOs(List<AvailableCouponInfo> coupons) {
        if (coupons == null) {
            return Collections.emptyList();
        }
        return coupons.stream()
                .map(c -> CouponInfoDTO.builder()
                        .userCouponId(c.getUserCouponId())
                        .templateId(c.getTemplateId())
                        .spuId(c.getSpuId())
                        .discountAmount(c.getDiscountAmount())
                        .validUntil(c.getValidUntil())
                        .build())
                .collect(Collectors.toList());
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
                            .specs(sku.getSpecs() == null ? Collections.emptyList()
                                : sku.getSpecs().stream()
                                    .map(spec -> SkuSpecDTO.builder()
                                        .specKeyId(spec.getSpecKeyId())
                                        .specName(spec.getSpecName())
                                        .specValueId(spec.getSpecValueId())
                                        .specValue(spec.getSpecValue())
                                        .build())
                                    .collect(Collectors.toList()))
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
