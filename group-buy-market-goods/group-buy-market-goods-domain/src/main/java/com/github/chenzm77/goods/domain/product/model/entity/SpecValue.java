package com.github.chenzm77.goods.domain.product.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SpecValue implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    private Long spuId;
    private Long specKeyId;
    private String specValue;
    private String image;
    private Integer sortOrder;
}
