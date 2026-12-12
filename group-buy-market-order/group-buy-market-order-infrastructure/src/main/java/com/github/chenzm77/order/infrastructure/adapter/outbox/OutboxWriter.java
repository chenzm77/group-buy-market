package com.github.chenzm77.order.infrastructure.adapter.outbox;

import com.alibaba.fastjson.JSON;
import com.github.chenzm77.order.infrastructure.dao.po.MqOutboxPO;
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

/**
 * Outbox 消息发布器：职责只有两项——
 * 1. 把 payload 序列化并插入 mq_outbox(PENDING)；
 * 2. 当前事务提交后触发一次 dispatcher.dispatchAsync(messageId)。
 *
 * 约束：
 * - 当前存在 Spring 事务时，Outbox INSERT 自动加入同一个数据源事务；回滚时绝不能发送。
 * - afterCommit 发送失败只记日志，不影响已提交的业务；扫描任务负责补发。
 * - 当前没有事务时，INSERT 提交后可立即 dispatch。
 * - Outbox INSERT 失败必须抛出异常，禁止 best-effort；dedup_key 唯一键冲突按"已发布过"幂等跳过。
 */
@Slf4j
@Component
public class OutboxWriter {

    public static final String SOURCE_SERVICE = "order";

    @Resource
    private OutboxRepository outboxRepository;

    @Resource
    private OutboxDispatcher outboxDispatcher;

    public String publish(String topic, String tag, Object payload,
                          String businessKey, String dedupKey, String shardingKey) {
        return doPublish(topic, tag, payload, businessKey, dedupKey, shardingKey, null);
    }

    public String publishDelay(String topic, String tag, Object payload,
                               String businessKey, String dedupKey, String shardingKey,
                               long deliverAtEpochSecond) {
        return doPublish(topic, tag, payload, businessKey, dedupKey, shardingKey, deliverAtEpochSecond);
    }

    private String doPublish(String topic, String tag, Object payload,
                             String businessKey, String dedupKey, String shardingKey, Long deliverAt) {
        long now = Instant.now().getEpochSecond();
        String messageId = UUID.randomUUID().toString().replace("-", "");
        MqOutboxPO po = MqOutboxPO.builder()
                .messageId(messageId)
                .messageType(tag)
                .topic(topic)
                .tag(tag)
                .sourceService(SOURCE_SERVICE)
                .businessKey(businessKey)
                .dedupKey(dedupKey)
                .shardingKey(shardingKey)
                .payloadJson(JSON.toJSONString(payload))
                .deliverAt(deliverAt)
                .status(OutboxStatus.PENDING)
                .retryCount(0)
                .createTime(now)
                .updateTime(now)
                .build();
        // 将产生消息时的上下文随消息持久化，不依赖 afterCommit 或扫描线程的现场。
        // 只保存追踪上下文，不保存 Baggage，也不把追踪信息放进业务 payload。
        W3CTraceContextPropagator.getInstance().inject(Context.current(), po, (outbox, key, value) -> {
            if ("traceparent".equals(key)) {
                outbox.setTraceParent(value);
            } else if ("tracestate".equals(key)) {
                outbox.setTraceState(value);
            }
        });
        try {
            outboxRepository.insert(po);
        } catch (DuplicateKeyException e) {
            // 唯一键 (message_type, dedup_key) 冲突：同一条业务消息已存在，幂等跳过
            log.warn("outbox duplicate dedupKey, skip publish. topic={} tag={} dedupKey={}", topic, tag, dedupKey);
            return null;
        }

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    outboxDispatcher.dispatchAsync(messageId);
                }
            });
        } else {
            // 无事务（极少）：立即派发；失败由扫描任务补发
            outboxDispatcher.dispatchAsync(messageId);
        }
        return messageId;
    }

}
