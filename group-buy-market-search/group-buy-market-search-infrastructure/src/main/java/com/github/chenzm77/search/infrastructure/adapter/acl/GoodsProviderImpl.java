package com.github.chenzm77.search.infrastructure.adapter.acl;

import com.github.chenzm77.goods.api.v1_0_0.IGoodsService;
import com.github.chenzm77.goods.api.v1_0_0.dto.ProductIndexSnapshotDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.ProductIndexSnapshotRequestDTO;
import com.github.chenzm77.search.domain.product.acl.GoodsProvider;
import com.github.chenzm77.search.domain.product.model.vo.ProductIndexVO;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.stream.Collectors;

@Component
public class GoodsProviderImpl implements GoodsProvider {

    @DubboReference(version = IGoodsService.VERSION)
    private IGoodsService goodsService;

    @Override
    public ProductIndexVO getProductIndexSnapshot(Long spuId) {
        ProductIndexSnapshotDTO dto = goodsService.queryProductIndexSnapshot(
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
