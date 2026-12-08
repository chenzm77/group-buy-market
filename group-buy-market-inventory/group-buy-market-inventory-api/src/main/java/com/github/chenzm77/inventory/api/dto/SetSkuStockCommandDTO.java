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
public class SetSkuStockCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long skuId;
    /** 设置后的总量，包含可用、锁定及已售库存。 */
    private Integer totalStock;
}
