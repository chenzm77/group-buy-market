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

    private Long skuId;
    private Long seckillPrice;
    /** v2.1：活动剩余额度 */
    private Integer availableQuota;
    /** AVAILABLE / EXHAUSTED / UNKNOWN（额度暂不可知） */
    private String quotaStatus;
}
