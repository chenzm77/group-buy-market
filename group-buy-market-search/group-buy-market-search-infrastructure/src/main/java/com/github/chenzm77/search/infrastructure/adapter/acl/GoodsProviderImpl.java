package com.github.chenzm77.search.infrastructure.adapter.acl;

import com.github.chenzm77.goods.api.IGoodsService;
import com.github.chenzm77.goods.api.dto.ProductDetailDTO;
import com.github.chenzm77.goods.api.dto.ProductDetailRequestDTO;
import com.github.chenzm77.search.domain.product.acl.GoodsProvider;
import com.github.chenzm77.search.domain.product.model.vo.ProductDetailVO;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.stream.Collectors;

@Component
public class GoodsProviderImpl implements GoodsProvider {

    @DubboReference(version = "1.0.0")
    private IGoodsService goodsService;

    @Override
    public ProductDetailVO getProductDetail(Long spuId) {
        ProductDetailDTO dto = goodsService.queryProductDetail(ProductDetailRequestDTO.builder().spuId(spuId).build());
        if (dto == null) {
            return null;
        }
        return toProductDetailVO(dto);
    }

    private ProductDetailVO toProductDetailVO(ProductDetailDTO dto) {
        return ProductDetailVO.builder()
                .spuId(dto.getSpuId())
                .spuName(dto.getSpuName())
                .mainImage(dto.getMainImage())
                .tags(dto.getTags())
                .sales(dto.getSales())
                .status(dto.getStatus())
                .createTime(null)
                .skus(dto.getSkus() == null ? Collections.emptyList()
                        : dto.getSkus().stream()
                                .map(s -> ProductDetailVO.SkuBrief.builder()
                                        .skuId(s.getSkuId())
                                        .price(s.getPrice())
                                        .status(s.getStatus())
                                        .build())
                                .collect(Collectors.toList()))
                .activity(toActivityBrief(dto.getActivity()))
                .build();
    }

    private ProductDetailVO.ActivityBrief toActivityBrief(com.github.chenzm77.goods.api.dto.ActivityDTO activity) {
        if (activity == null) {
            return null;
        }
        return ProductDetailVO.ActivityBrief.builder()
                .activityId(activity.getActivityId())
                .name(activity.getName())
                .startTime(activity.getStartTime())
                .endTime(activity.getEndTime())
                .status(activity.getStatus())
                .items(activity.getItems() == null ? Collections.emptyList()
                        : activity.getItems().stream()
                                .map(i -> ProductDetailVO.ActivityItemBrief.builder()
                                        .activityItemId(i.getActivityItemId())
                                        .skuId(i.getSkuId())
                                        .seckillPrice(i.getSeckillPrice())
                                        .build())
                                .collect(Collectors.toList()))
                .build();
    }
}
