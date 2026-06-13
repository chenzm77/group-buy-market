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
public class RefundInventoryCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String refundId;
    private Long orderId;
    private Long skuId;
    private Long activityId;
    private Integer quantity;
}
