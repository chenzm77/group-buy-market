package com.github.chenzm77.search.domain.product.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductDetailVO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long spuId;
    private String spuName;
    private String mainImage;
    private List<String> tags;
    private Long sales;
    private Integer status;
    private Long createTime;
    private List<SkuBrief> skus;
    private ActivityBrief activity;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SkuBrief implements Serializable {
        private Long skuId;
        private Long price;
        private Integer status;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ActivityBrief implements Serializable {
        private Long activityId;
        private String name;
        private Long startTime;
        private Long endTime;
        private Integer status;
        private List<ActivityItemBrief> items;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ActivityItemBrief implements Serializable {
        private Long activityItemId;
        private Long skuId;
        private Long seckillPrice;
    }
}
