package com.github.chenzm77.goods.domain.sales.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;

/** 销量投影消费日志（同一事务先插 log 再更新 stats，保证幂等） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SalesEventLog implements Serializable {
    private static final long serialVersionUID = 1L;

    private String eventId;
    private String messageType;
    private Long orderId;
    private Long spuId;
    private Long createTime;

    public static SalesEventLog of(String eventId, String messageType, Long orderId, Long spuId) {
        return SalesEventLog.builder()
                .eventId(eventId).messageType(messageType)
                .orderId(orderId).spuId(spuId)
                .createTime(Instant.now().getEpochSecond())
                .build();
    }
}
