package com.github.chenzm77.goods.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ActivityItemDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long activityItemId;
    private Long skuId;
    private Long seckillPrice;
    private Integer perUserLimit;
    /** v2.1：活动剩余额度 */
    private Integer availableQuota;
    /** v2.1：AVAILABLE / EXHAUSTED */
    private String quotaStatus;
}
