package com.github.chenzm77.goods.infrastructure.dao.po;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SalesEventLogPO {
    private String eventId;
    private String messageType;
    private Long orderId;
    private Long spuId;
    private Long createTime;
}
