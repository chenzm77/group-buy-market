package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.goods.api.IGoodsService;
import com.github.chenzm77.goods.api.dto.ProductDetailRequestDTO;
import com.github.chenzm77.order.domain.acl.GoodsProvider;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.order.types.exception.AppException;
import lombok.var;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class GoodsProviderImpl implements GoodsProvider {

    @DubboReference(version = "1.0.0")
    private IGoodsService goodsService;

    @Override
    public ProductInfo validateProduct(Long spuId, Long skuId, Long activityId) {
        var resp = goodsService.queryProductDetail(
                ProductDetailRequestDTO.builder().spuId(spuId).build());
        if (!ResponseCode.SUCCESS.getCode().equals(resp.getCode())) {
            throw new AppException(resp.getCode(), resp.getMsg());
        }
        var detail = resp.getData();

        // SPU 上架状态：1=上架
        boolean spuOnShelf = detail.getStatus() != null && detail.getStatus() == 1;

        // SKU 价格
        Long skuPrice = null;
        if (detail.getSkus() != null) {
            skuPrice = detail.getSkus().stream()
                    .filter(s -> s.getSkuId().equals(skuId))
                    .findFirst().map(s -> s.getPrice()).orElse(null);
        }
        if (skuPrice == null) throw new AppException(ResponseCode.SKU_NOT_FOUND.getCode(), "SKU不存在");

        // 活动校验（拼团订单）
        Boolean activityValid = null;
        Long activityItemPrice = null;
        if (activityId != null) {
            var activity = detail.getActivity();
            if (activity == null) throw new AppException(ResponseCode.ACTIVITY_INVALID.getCode(), "活动不存在");

            long now = Instant.now().getEpochSecond();
            activityValid = activity.getStatus() != null && activity.getStatus() == 1
                    && activity.getStartTime() != null && activity.getStartTime() <= now
                    && activity.getEndTime() != null && activity.getEndTime() >= now;

            // 活动 SKU 价格
            if (activity.getItems() != null) {
                activityItemPrice = activity.getItems().stream()
                        .filter(i -> i.getSkuId().equals(skuId))
                        .findFirst().map(i -> i.getSeckillPrice()).orElse(null);
            }
        }

        return ProductInfo.builder()
                .spuId(spuId).skuId(skuId)
                .skuPrice(skuPrice).activityItemPrice(activityItemPrice)
                .spuOnShelf(spuOnShelf).activityValid(activityValid)
                .build();
    }
}
