package com.github.chenzm77.goods.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateSkuCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long skuId;
    private Long spuId;
    private Long price;
    private String image;
    private Integer status;
}
