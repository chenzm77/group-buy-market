package com.github.chenzm77.inventory.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StockResponseDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long skuId;
    private Integer totalStock;
    private Integer availableStock;
    private Integer lockedStock;
    private Integer soldStock;
    private Integer unavailableStock;
    private Long activityId;
    private Integer totalQuota;
    private Integer availableQuota;
    private Integer lockedQuota;
    private Integer usedQuota;
}
