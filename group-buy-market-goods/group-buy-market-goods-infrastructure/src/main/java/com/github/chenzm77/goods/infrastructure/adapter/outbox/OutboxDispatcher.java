package com.github.chenzm77.goods.infrastructure.adapter.outbox;

import com.github.chenzm77.goods.infrastructure.dao.po.MqOutboxPO;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.apache.rocketmq.spring.support.RocketMQHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import java.time.Instant;

@Slf4j
@Component
public class OutboxDispatcher {
    @Resource
    private RocketMQTemplate rocketMQTemplate;
    @Resource
    private OutboxRepository repository;

    public void dispatch(String messageId) {
        MqOutboxPO po = repository.findById(messageId);
        if (po == null || "SENT".equals(po.getStatus())) {
            return;
        }
        try {
            Message<String> message = MessageBuilder.withPayload(po.getPayloadJson())
                    .setHeader(RocketMQHeaders.KEYS, po.getMessageId())
                    .setHeader("messageId", po.getMessageId())
                    .setHeader("schemaVersion", po.getSchemaVersion())
                    .setHeader("source", po.getSourceService())
                    .setHeader("businessKey", po.getBusinessKey())
                    .build();
            String destination = po.getTopic() + (po.getTag() == null ? "" : ":" + po.getTag());
            SendResult result = rocketMQTemplate.syncSend(destination, message, 3000);
            if (result == null) {
                throw new IllegalStateException("RocketMQ returned null SendResult");
            }
            repository.markSent(messageId);
            log.debug("event=goods.outbox.sent messageId={} topic={} tag={}", messageId, po.getTopic(), po.getTag());
        } catch (Exception e) {
            repository.markRetry(messageId,
                    Instant.now().getEpochSecond() + backoff(po.getRetryCount()), e.getMessage());
            log.warn("goods outbox dispatch failed messageId={}", messageId, e);
        }
    }

    public int dispatchDue(int limit) {
        java.util.List<MqOutboxPO> records = repository.findPending(Instant.now().getEpochSecond(), limit);
        records.forEach(record -> dispatch(record.getMessageId()));
        return records.size();
    }

    private long backoff(Integer retryCount) {
        int value = retryCount == null ? 0 : retryCount;
        return value == 0 ? 5 : value == 1 ? 30 : value == 2 ? 60 : value == 3 ? 300 : 600;
    }
}
