package com.github.chenzm77.order.domain.strategy;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderPlaceContext {
    private String requestId;
    private Long userId;
    private Long spuId;
    private Long skuId;
    private Integer quantity;
    private Long amount;
    private Long addressId;
    private String orderType;
    private Long activityId;
    private Long teamId;
    private String groupAction;
    private Integer groupSize;
}
