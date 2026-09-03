package com.github.chenzm77.goods.infrastructure.dao.po;

import lombok.Data;

@Data
public class SpuPO {
    private Long id;
    private String name;
    private String mainImage;
    private String carouselImages;
    private String detailImages;
    private String tags;
    private Integer status;
    private Long createTime;
    private Long updateTime;
}
