package com.github.chenzm77.goods.infrastructure.dao.po;

import lombok.Data;

@Data
public class SpecValuePO {
    private Long id;
    private Long spuId;
    private Long specKeyId;
    private String specValue;
    private String image;
    private Integer sortOrder;
    private Long createTime;
    private Long updateTime;
}
