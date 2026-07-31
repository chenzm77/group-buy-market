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
public class LockInventoryResponseDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String requestId;
    private Boolean success;
    private Long deductionId;        // 兼容旧字段，语义同 orderInventoryId
    private Long orderInventoryId;   // v2.0 新增
    private String status;           // v2.0 新增：OrderInventory 状态
}