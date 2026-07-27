package com.github.chenzm77.goods.domain.product.model.entity;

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
public class SpecKey implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    private Long spuId;
    private String specName;
    private Boolean imageEnabled;
    private Integer sortOrder;
    private List<SpecValue> values;
}
