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
public class UpdateSpuCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long spuId;
    private String spuName;
    private String mainImage;
    private List<String> carouselImages;
    private List<String> detailImages;
    private List<String> tags;
    private Integer status;
}
