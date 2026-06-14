package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.goods.api.IGoodsService;
import com.github.chenzm77.goods.api.dto.ProductDetailRequestDTO;
import com.github.chenzm77.order.domain.acl.GoodsProvider;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.order.types.exception.AppException;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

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
        boolean saleable = detail.getStatus() != null && detail.getStatus() == 1;

        Long price = null;
        if (detail.getSkus() != null) {
            price = detail.getSkus().stream()
                    .filter(s -> s.getSkuId().equals(skuId))
                    .findFirst()
                    .map(s -> s.getPrice())
                    .orElse(null);
        }

        if (price == null) {
            throw new AppException(ResponseCode.SKU_NOT_FOUND.getCode(), "SKU不存在");
        }

        return ProductInfo.builder()
                .spuId(spuId).skuId(skuId).price(price).saleable(saleable)
                .build();
    }
}
