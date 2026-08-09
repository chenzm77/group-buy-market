package com.github.chenzm77.goods.domain.product.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/** 搜索索引快照（domain VO，app 层转 ProductIndexSnapshotDTO） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductIndexSnapshot implements Serializable {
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
