package com.github.chenzm77.groupbuy.infrastructure.dao.po;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MqOutboxPO {
    private String messageId;
    private String messageType;
    private String topic;
    private String tag;
    private String sourceService;
    private String businessKey;
    private String dedupKey;
    private String shardingKey;
    private String payloadJson;
    /** W3C 传播上下文：写入时保存，重试时保持不变；无追踪时为空。 */
    private String traceParent;
    private String traceState;
    private Long deliverAt;
    private String status;
    private Integer retryCount;
    private Long nextRetryTime;
    private String lastError;
    private Long createTime;
    private Long updateTime;
    private Long sentTime;
}
