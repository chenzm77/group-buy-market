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
public class ReleaseInventoryCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long skuId;
    private Long activityId;
    private Integer quantity;
    /** v2.1：释放原因（取消/超时等） */
    private String reason;
}
