package com.github.chenzm77.goods.domain.product.model.valueobject;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SkuSpec implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long specKeyId;
    private String specName;
    private Long specValueId;
    private String specValue;
}
