package com.github.chenzm77.goods.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/** 搜索索引专用商品快照（只含公共检索字段，不返回 groupbuy/marketing/用户数据） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductIndexSnapshotDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long spuId;
    private Long productVersion;
    private String name;
    private List<String> tags;
    private String mainImage;
    private Integer status;
    private Long createTime;
    private List<SkuPriceItem> skuPrices;
    private List<ActivitySnapshot> activities;
    private SalesSnapshot sales;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SkuPriceItem implements Serializable {
        private Long skuId;
        private Long price;
        private Integer status;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ActivitySnapshot implements Serializable {
        private Long activityId;
        private Long startTime;
        private Long endTime;
        private Long minPrice;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SalesSnapshot implements Serializable {
        private Long effective;
        private Long version;
    }
}
