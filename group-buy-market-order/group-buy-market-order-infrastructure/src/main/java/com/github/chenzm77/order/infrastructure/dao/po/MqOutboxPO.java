package com.github.chenzm77.order.infrastructure.dao.po;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * mq_outbox PO：Order 事务性 Outbox 消息（同一本地事务插入，事务提交后发送）。
 * 状态：PENDING/SENT；message_id 为唯一权威投递 ID，重试不变。
 */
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
    /** epoch 秒；NULL 表示立即消息 */
    private Long deliverAt;
    private String status;
    private Integer retryCount;
    private Long nextRetryTime;
    private String lastError;
    private Long createTime;
    private Long updateTime;
    private Long sentTime;
}
