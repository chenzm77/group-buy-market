package com.github.chenzm77.groupbuy.infrastructure.dao.po;

import lombok.Data;
import java.util.Date;

@Data
public class IdSegmentPO {
    private String bizTag;
    private Long maxId;
    private Integer step;
    private Date updateTime;
}
