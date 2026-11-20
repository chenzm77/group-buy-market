package com.github.chenzm77.marketing.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 批量补价入参：一页 SPU 的公共最低价 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SpuPriceContextDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long spuId;
    private Long normalMinPrice;
    private Long groupMinPrice;
}
