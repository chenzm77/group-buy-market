package com.github.chenzm77.search.infrastructure.adapter.acl;

import com.github.chenzm77.goods.api.IGoodsService;
import com.github.chenzm77.goods.api.dto.ProductIndexSnapshotDTO;
import com.github.chenzm77.goods.api.dto.ProductIndexSnapshotRequestDTO;
import com.github.chenzm77.search.domain.product.acl.GoodsProvider;
import com.github.chenzm77.search.domain.product.model.vo.ProductIndexVO;

import java.util.Collections;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public class GoodsProviderImpl implements GoodsProvider {

    private final Supplier<IGoodsService> selectedGoodsService;

    public GoodsProviderImpl(Supplier<IGoodsService> selectedGoodsService) {
        this.selectedGoodsService = selectedGoodsService;
    }

    @Override
    public ProductIndexVO getProductIndexSnapshot(Long spuId) {
        ProductIndexSnapshotDTO dto = selectedGoodsService.get().queryProductIndexSnapshot(
                ProductIndexSnapshotRequestDTO.builder().spuId(spuId).build());
        if (dto == null) {
            return null;
        }
        return toProductIndexVO(dto);
    }

    private ProductIndexVO toProductIndexVO(ProductIndexSnapshotDTO dto) {
        return ProductIndexVO.builder()
                .spuId(dto.getSpuId())
                .name(dto.getName())
                .tags(dto.getTags())
                .mainImage(dto.getMainImage())
                .status(dto.getStatus())
                .createTime(dto.getCreateTime())
                .skuPrices(dto.getSkuPrices() == null ? Collections.emptyList()
                        : dto.getSkuPrices().stream()
                                .map(s -> ProductIndexVO.SkuPrice.builder()
                                        .skuId(s.getSkuId()).price(s.getPrice()).status(s.getStatus()).build())
                                .collect(Collectors.toList()))
                .activity(toActivityIndex(dto.getActivity()))
                .sales(toSalesIndex(dto.getSales()))
                .build();
    }

    private ProductIndexVO.ActivityIndex toActivityIndex(ProductIndexSnapshotDTO.ActivitySnapshot a) {
        if (a == null) {
            return null;
        }
        return ProductIndexVO.ActivityIndex.builder()
                .activityId(a.getActivityId()).status(a.getStatus())
                .startTime(a.getStartTime()).endTime(a.getEndTime())
                .items(a.getItems() == null ? Collections.emptyList()
                        : a.getItems().stream()
                                .map(i -> ProductIndexVO.ActivityItemIndex.builder()
                                        .skuId(i.getSkuId()).activityPrice(i.getActivityPrice()).build())
                                .collect(Collectors.toList()))
                .build();
    }

    private ProductIndexVO.SalesIndex toSalesIndex(ProductIndexSnapshotDTO.SalesSnapshot s) {
        if (s == null) {
            return null;
        }
        return ProductIndexVO.SalesIndex.builder()
                .effective(s.getEffective()).refunded(s.getRefunded())
                .net(s.getNet()).version(s.getVersion())
                .build();
    }
}
