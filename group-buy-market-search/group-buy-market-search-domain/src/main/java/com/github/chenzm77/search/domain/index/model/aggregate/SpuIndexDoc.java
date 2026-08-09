package com.github.chenzm77.search.domain.index.model.aggregate;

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
public class SpuIndexDoc implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long spuId;
    private String spuName;
    private List<String> tags;
    private String mainImage;
    private Long minPrice;
    private Long activityMinPrice;
    /** v2.1：公共排序价（min(minPrice, 有效活动activityMinPrice)），查询时按活动时效动态取 */
    private Long publicSortPrice;
    private Long sortPrice;
    /** v2.1：活动 id / 活动状态(1启用) / 起止时间（查询时按当前时间判断） */
    private Long activityId;
    private Long startTime;
    private Long endTime;
    private Integer activityStatus;
    /** v2.1：销量投影（绝对值 + version 抗乱序） */
    private Long effective;
    private Long refunded;
    private Long net;
    private Long projectionVersion;
    private Long sales;
    private Integer status;
    private Long createTime;
}
