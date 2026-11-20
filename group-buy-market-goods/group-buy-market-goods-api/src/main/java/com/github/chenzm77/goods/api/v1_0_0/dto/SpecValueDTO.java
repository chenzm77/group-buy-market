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
public class SpecValueDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long specValueId;
    private String specValue;
    private String image;
    private Integer sortOrder;
}
