package com.github.chenzm77.groupbuy.infrastructure.adapter.outbox;

import com.alibaba.fastjson.JSON;
import com.github.chenzm77.groupbuy.infrastructure.dao.po.MqOutboxPO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.annotation.Resource;
import java.time.Instant;
import java.util.UUID;

@Slf4j
@Component
public class OutboxWriter {
    @Resource private OutboxRepository repository;
    @Resource private OutboxDispatcher dispatcher;

    public String publish(String topic, String tag, Object payload, int schemaVersion,
                          String businessKey, String dedupKey, Long deliverAt) {
        long now = Instant.now().getEpochSecond();
        String messageId = UUID.randomUUID().toString().replace("-", "");
        MqOutboxPO record = MqOutboxPO.builder()
                .messageId(messageId).messageType(tag).schemaVersion(schemaVersion)
                .topic(topic).tag(tag).sourceService("groupbuy")
                .businessKey(businessKey).dedupKey(dedupKey).shardingKey(businessKey)
                .payloadJson(JSON.toJSONString(payload)).deliverAt(deliverAt)
                .status("PENDING").retryCount(0).createTime(now).updateTime(now).build();
        try {
            repository.insert(record);
        } catch (DuplicateKeyException duplicate) {
            log.debug("groupbuy outbox logical duplicate tag={} dedupKey={}", tag, dedupKey);
            return null;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { dispatcher.dispatch(messageId); }
            });
        } else {
            dispatcher.dispatch(messageId);
        }
        return messageId;
    }
}
