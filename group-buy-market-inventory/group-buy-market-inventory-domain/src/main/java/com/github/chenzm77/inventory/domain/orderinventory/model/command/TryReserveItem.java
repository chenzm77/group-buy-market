package com.github.chenzm77.inventory.domain.orderinventory.model.command;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 库存 Try 请求中的单个 SKU 明细（领域 Command 入参，不依赖 api DTO） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TryReserveItem implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long skuId;
    private Integer quantity;
}
