package com.github.chenzm77.fulfillment.infrastructure.adapter.outbox;

import com.alibaba.fastjson.JSON;
import com.github.chenzm77.fulfillment.infrastructure.dao.po.MqOutboxPO;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import jakarta.annotation.Resource;
import java.time.Instant;
import java.util.UUID;

/** 把业务消息与 Fulfillment 本地业务数据放在同一个数据库事务中提交。 */
@Slf4j
@Component
public class OutboxWriter {
    private static final String SOURCE_SERVICE = "fulfillment";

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
        // 保存消息产生时的上下文，不依赖提交后回调或扫描线程的现场。
        // 只保存追踪上下文，不保存 Baggage，也不修改业务 payload。
        W3CTraceContextPropagator.getInstance().inject(Context.current(), record, (outbox, key, value) -> {
            if ("traceparent".equals(key)) {
                outbox.setTraceParent(value);
            } else if ("tracestate".equals(key)) {
                outbox.setTraceState(value);
            }
        });
        try {
            repository.insert(record);
        } catch (DuplicateKeyException duplicate) {
            log.debug("fulfillment outbox logical duplicate tag={} dedupKey={}", tag, dedupKey);
            return null;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    dispatcher.dispatchAsync(messageId);
                }
            });
        } else {
            dispatcher.dispatchAsync(messageId);
        }
        return messageId;
    }
}
