package com.github.chenzm77.search.domain.product.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/** 搜索索引构建用的商品快照（映射 goods 的 queryProductIndexSnapshot） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductIndexVO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long spuId;
    private String name;
    private List<String> tags;
    private String mainImage;
    private Integer status;
    private Long createTime;
    private List<SkuPrice> skuPrices;
    private ActivityIndex activity;
    private SalesIndex sales;

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class SkuPrice implements Serializable {
        private Long skuId;
        private Long price;
        private Integer status;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class ActivityIndex implements Serializable {
        private Long activityId;
        private Integer status;
        private Long startTime;
        private Long endTime;
        private List<ActivityItemIndex> items;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class ActivityItemIndex implements Serializable {
        private Long skuId;
        private Long activityPrice;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class SalesIndex implements Serializable {
        private Long effective;
        private Long refunded;
        private Long net;
        private Long version;
    }
}
