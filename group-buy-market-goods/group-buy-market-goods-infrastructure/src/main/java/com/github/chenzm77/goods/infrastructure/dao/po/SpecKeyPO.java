package com.github.chenzm77.goods.infrastructure.dao.po;

import lombok.Data;

@Data
public class SpecKeyPO {
    private Long id;
    private Long spuId;
    private String specName;
    private Integer imageEnabled;
    private Integer sortOrder;
    private Long createTime;
    private Long updateTime;
}
