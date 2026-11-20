package com.github.chenzm77.order.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 下单请求中的单个 SKU 明细（一单一 SPU、多 SKU、同 SKU 合并） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateOrderItemDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long skuId;
    private Integer quantity;
}
