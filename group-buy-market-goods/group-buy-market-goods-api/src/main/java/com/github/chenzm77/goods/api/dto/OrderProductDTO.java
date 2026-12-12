package com.github.chenzm77.goods.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/** Goods 校验通过后提供给 Order 的商品价格和成团人数。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderProductDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private List<SkuPrice> skuPrices;
    private Integer groupSize;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SkuPrice implements Serializable {
        private static final long serialVersionUID = 1L;

        private Long skuId;
        private String spuName;
        private String image;
        private String specDescription;
        private Long skuPrice;
        private Long activityPrice;
    }
}
