package com.github.chenzm77.marketing.infrastructure.dao.po;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotteryPrizePO {
    private Long prizeId;
    private Long activityId;
    private String label;
    private Integer displayOrder;
    private String prizeType;
    private Long prizeRefId;
    private Integer weight;
    private Long totalStock;
    private Long availableStock;
    private String status;
    private Long version;
}
