package com.github.chenzm77.inventory.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 库存 TCC Try 响应（成功响应丢失后重试返回原结果） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TryReserveOrderInventoryResponseDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    /** RESERVED / CREATION_CANCELLED */
    private String status;
}
