package com.github.chenzm77.goods.api.v1_0_0.dto;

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
public class SpecKeyDefinitionDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String specName;
    private Boolean imageEnabled;
    private Integer sortOrder;
    private List<SpecValueDefinitionDTO> values;
}
