package com.github.chenzm77.goods.infrastructure.adapter.outbox;

import com.alibaba.fastjson.JSON;
import com.github.chenzm77.goods.infrastructure.dao.po.MqOutboxPO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import jakarta.annotation.Resource;
import java.time.Instant;
import java.util.UUID;

/** 把业务消息与 Goods 本地业务数据放在同一个数据库事务中提交。 */
@Slf4j
@Component
public class OutboxWriter {
    private static final String SOURCE_SERVICE = "goods";

    @Resource
    private OutboxRepository repository;
    @Resource
    private OutboxDispatcher dispatcher;

    public String publish(String topic, String tag, Object payload,
                          String businessKey, String dedupKey, String shardingKey) {
        long now = Instant.now().getEpochSecond();
        String messageId = UUID.randomUUID().toString().replace("-", "");
        MqOutboxPO record = MqOutboxPO.builder()
                .messageId(messageId)
                .messageType(tag)
                .schemaVersion(1)
                .topic(topic)
                .tag(tag)
                .sourceService(SOURCE_SERVICE)
                .businessKey(businessKey)
                .dedupKey(dedupKey)
                .shardingKey(shardingKey)
                .payloadJson(JSON.toJSONString(payload))
                .status("PENDING")
                .retryCount(0)
                .createTime(now)
                .updateTime(now)
                .build();
        try {
            repository.insert(record);
        } catch (DuplicateKeyException duplicate) {
            log.debug("goods outbox logical duplicate tag={} dedupKey={}", tag, dedupKey);
            return null;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    dispatcher.dispatch(messageId);
                }
            });
        } else {
            dispatcher.dispatch(messageId);
        }
        return messageId;
    }
}
