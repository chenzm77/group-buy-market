package com.github.chenzm77.order.infrastructure.dao.po;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * mq_publish_record PO：生产可靠发布账本（order 服务）。
 * 状态：INIT/SENT/CONFIRMED/FAILED。message_id 为业务消息主键（PK）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MqPublishRecordPO {
    private String messageId;
    private String messageType;
    private Integer schemaVersion;
    private String topic;
    private String tag;
    private String businessKey;
    private String payloadJson;
    private String publishStatus;
    private Integer retryCount;
    private Long nextRetryTime;
    private String lastError;
    private Long createTime;
    private Long updateTime;
}
