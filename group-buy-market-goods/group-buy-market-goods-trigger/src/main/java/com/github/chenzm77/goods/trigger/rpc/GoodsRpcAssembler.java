package com.github.chenzm77.goods.trigger.rpc;

import com.github.chenzm77.goods.api.dto.ActivityCommandDTO;
import com.github.chenzm77.goods.api.dto.ActivityDTO;
import com.github.chenzm77.goods.api.dto.ActivityItemCommandDTO;
import com.github.chenzm77.goods.api.dto.ActivityItemDTO;
import com.github.chenzm77.goods.api.dto.ActivityStatsDTO;
import com.github.chenzm77.goods.api.dto.CouponInfoDTO;
import com.github.chenzm77.goods.api.dto.CreateSkuCommandDTO;
import com.github.chenzm77.goods.api.dto.CreateSpuCommandDTO;
import com.github.chenzm77.goods.api.dto.ProductDetailDTO;
import com.github.chenzm77.goods.api.dto.ProductIndexSnapshotDTO;
import com.github.chenzm77.goods.api.dto.SkuDTO;
import com.github.chenzm77.goods.api.dto.SkuSpecDTO;
import com.github.chenzm77.goods.api.dto.SpecKeyDTO;
import com.github.chenzm77.goods.api.dto.SpecKeyDefinitionDTO;
import com.github.chenzm77.goods.api.dto.SpecValueDTO;
import com.github.chenzm77.goods.api.dto.SpecValueDefinitionDTO;
import com.github.chenzm77.goods.api.dto.UpdateSkuCommandDTO;
import com.github.chenzm77.goods.api.dto.UpdateSpuCommandDTO;
import com.github.chenzm77.goods.api.dto.WaitingTeamDTO;
import com.github.chenzm77.goods.domain.activity.model.aggregate.Activity;
import com.github.chenzm77.goods.domain.activity.model.entity.ActivityItem;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.model.entity.SpecKey;
import com.github.chenzm77.goods.domain.product.model.entity.SpecValue;
import com.github.chenzm77.goods.domain.product.model.vo.AvailableCouponInfo;
import com.github.chenzm77.goods.domain.product.model.vo.GroupBuyShopDetail;
import com.github.chenzm77.goods.domain.product.model.vo.GroupBuyTeamBrief;
import com.github.chenzm77.goods.domain.product.model.vo.ProductIndexSnapshot;
import com.github.chenzm77.goods.domain.product.model.vo.SaleableInventoryVO;
import com.github.chenzm77.goods.domain.service.GoodsDomainService;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** RPC 契约与内部模型的显式适配；只转换数据，不承接事务或业务规则。 */
final class GoodsRpcAssembler {

    private GoodsRpcAssembler() {
    }

    static Spu toCreateSpu(CreateSpuCommandDTO request) {
        return Spu.builder()
                .name(request.getSpuName())
                .mainImage(request.getMainImage())
                .carouselImages(request.getCarouselImages())
                .detailImages(request.getDetailImages())
                .tags(request.getTags())
                .specKeys(toSpecKeys(request.getSpecKeys()))
                .build();
    }

    static Spu toUpdateSpu(UpdateSpuCommandDTO request) {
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

    static List<SpecKey> toSpecKeys(List<SpecKeyDefinitionDTO> specKeyDTOs) {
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

    static List<SpecValue> toSpecValues(List<SpecValueDefinitionDTO> specValueDTOs) {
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

    static Sku toCreateSku(CreateSkuCommandDTO request) {
        return Sku.builder()
                .spuId(request.getSpuId())
                .price(request.getPrice())
                .image(request.getImage())
                .status(request.getStatus())
                .build();
    }

    static Sku toUpdateSku(UpdateSkuCommandDTO request) {
        return Sku.builder()
                .id(request.getSkuId())
                .spuId(request.getSpuId())
                .price(request.getPrice())
                .image(request.getImage())
                .status(request.getStatus())
                .build();
    }

    static Activity toActivity(ActivityCommandDTO request) {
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

    static List<ActivityItem> toActivityItems(List<ActivityItemCommandDTO> items) {
        if (items == null) {
            return Collections.emptyList();
        }
        return items.stream().map(GoodsRpcAssembler::toActivityItem).collect(Collectors.toList());
    }

    static ActivityItem toActivityItem(ActivityItemCommandDTO request) {
        return ActivityItem.builder()
                .activityId(request.getActivityId())
                .skuId(request.getSkuId())
                .seckillPrice(request.getSeckillPrice())
                .perUserLimit(request.getPerUserLimit())
                .build();
    }

    static ProductDetailDTO toDetailDTO(GoodsDomainService.ProductDetailResult result) {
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

    static List<CouponInfoDTO> toCouponDTOs(List<AvailableCouponInfo> coupons) {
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

    static ActivityStatsDTO toActivityStatsDTO(GroupBuyShopDetail detail) {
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

    static List<WaitingTeamDTO> toWaitingTeamDTOs(List<GroupBuyTeamBrief> teams) {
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

    static List<SpecKeyDTO> toSpecKeyDTOs(List<SpecKey> specKeys) {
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

    static List<SpecValueDTO> toSpecValueDTOs(List<SpecValue> values) {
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

    static List<SkuDTO> toSkuDTOs(List<Sku> skus, Map<Long, SaleableInventoryVO> stockMap) {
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

    static ActivityDTO toActivityDTO(Activity activity, Map<Long, SaleableInventoryVO> stockMap) {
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

    static List<ActivityItemDTO> toActivityItemDTOs(List<ActivityItem> items, Map<Long, SaleableInventoryVO> stockMap) {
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

    static ProductIndexSnapshotDTO toIndexSnapshotDTO(ProductIndexSnapshot snap) {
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
}

