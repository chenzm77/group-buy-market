package com.github.chenzm77.fulfillment.infrastructure.dao.po;

import lombok.Data;

@Data
public class IdSegmentPO {
    private String bizTag;
    private Long maxId;
    private Integer step;
}
