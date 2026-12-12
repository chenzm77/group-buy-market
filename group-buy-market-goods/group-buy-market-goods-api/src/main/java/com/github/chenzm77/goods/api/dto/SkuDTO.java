package com.github.chenzm77.goods.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SkuDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long skuId;
    private List<SkuSpecDTO> specs;
    private Long price;
    private String image;
    private Integer status;
    /** v2.1：可售库存（inventory 批量查询） */
    private Integer availableStock;
    /** IN_STOCK / SOLD_OUT / UNKNOWN（库存暂不可知） */
    private String stockStatus;
}
