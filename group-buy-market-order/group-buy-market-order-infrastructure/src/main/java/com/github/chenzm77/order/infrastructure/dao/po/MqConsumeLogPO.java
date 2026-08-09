package com.github.chenzm77.order.infrastructure.dao.po;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * mq_consume_log PO：消费幂等日志，唯一键 (consumer_group, message_id)。
 * 状态：RECEIVED → PROCESSING → SUCCESS / RETRYABLE_FAILED / DEAD。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MqConsumeLogPO {
    private Long id;
    private String consumerGroup;
    private String messageId;
    private String messageType;
    private String consumeStatus;
    private String lastError;
    private Long createTime;
    private Long updateTime;
}
