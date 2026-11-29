package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.goods.api.IGoodsService;
import com.github.chenzm77.goods.api.dto.ProductDetailDTO;
import com.github.chenzm77.goods.api.dto.ProductDetailRequestDTO;
import com.github.chenzm77.order.domain.acl.GoodsProvider;
import com.github.chenzm77.order.types.enums.ResponseCode;

import java.time.Instant;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;

public class GoodsProviderImpl implements GoodsProvider {

    private final Supplier<IGoodsService> selectedGoodsService;

    public GoodsProviderImpl(Supplier<IGoodsService> selectedGoodsService) {
        this.selectedGoodsService = selectedGoodsService;
    }

    @Override
    public ProductInfo validateProduct(Long spuId, Long skuId, Long activityId) {
        ProductDetailDTO detail = queryProductDetail(spuId);

        boolean spuOnShelf = detail.getStatus() != null && detail.getStatus() == 1;

        Long skuPrice = null;
        if (detail.getSkus() != null) {
            skuPrice = detail.getSkus().stream()
                    .filter(s -> s.getSkuId().equals(skuId))
                    .findFirst().map(s -> s.getPrice()).orElse(null);
        }
        if (skuPrice == null) throw new AppException(
                ResponseCode.SKU_NOT_FOUND.getCode(),
                "SKU不存在",
                ResponseCode.SKU_NOT_FOUND.getCategory());

        Boolean activityValid = null;
        Long activityItemPrice = null;
        if (activityId != null) {
            if (detail.getActivity() == null)
                throw new AppException(
                        ResponseCode.ACTIVITY_INVALID.getCode(),
                        "活动不存在",
                        ResponseCode.ACTIVITY_INVALID.getCategory());

            long now = Instant.now().getEpochSecond();
            activityValid = detail.getActivity().getStatus() != null && detail.getActivity().getStatus() == 1
                    && detail.getActivity().getStartTime() != null && detail.getActivity().getStartTime() <= now
                    && detail.getActivity().getEndTime() != null && detail.getActivity().getEndTime() >= now;

            if (detail.getActivity().getItems() != null) {
                activityItemPrice = detail.getActivity().getItems().stream()
                        .filter(i -> i.getSkuId().equals(skuId))
                        .findFirst().map(i -> i.getSeckillPrice()).orElse(null);
            }
        }

        return ProductInfo.builder()
                .spuId(spuId).skuId(skuId)
                .skuPrice(skuPrice).activityItemPrice(activityItemPrice)
                .spuOnShelf(spuOnShelf).activityValid(activityValid)
                .groupSize(detail.getActivity() == null ? null : detail.getActivity().getGroupSize())
                .build();
    }

    private ProductDetailDTO queryProductDetail(Long spuId) {
        try {
            return selectedGoodsService.get().queryProductDetail(
                    ProductDetailRequestDTO.builder().spuId(spuId).build()).join();
        } catch (CompletionException error) {
            // 保持同步端口原有的异常语义，包括业务 AppException。
            if (error.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            if (error.getCause() instanceof Error cause) {
                throw cause;
            }
            throw error;
        }
    }
}
