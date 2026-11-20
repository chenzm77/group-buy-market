package com.github.chenzm77.inventory.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 库存 Try 请求中的单个 SKU 明细 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TryReserveOrderInventoryItemDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long skuId;
    private Integer quantity;
}
