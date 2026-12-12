package com.github.chenzm77.groupbuy.infrastructure.adapter.outbox;

import com.github.chenzm77.groupbuy.infrastructure.dao.po.MqOutboxPO;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.TextMapGetter;
import lombok.extern.slf4j.Slf4j;
import com.github.chenzm77.common.outbox.OutboxExecutor;
import jakarta.annotation.PreDestroy;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.apache.rocketmq.spring.support.RocketMQHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import java.time.Instant;
import java.util.List;

@Slf4j
@Component
public class OutboxDispatcher {
    private final OutboxExecutor executor = new OutboxExecutor();

    public void dispatchAsync(String messageId) {
        executor.submit(() -> dispatch(messageId));
    }

    @PreDestroy
    public void shutdown() {
        executor.close();
    }

    private static final TextMapGetter<MqOutboxPO> TRACE_GETTER = new TextMapGetter<>() {
        @Override
        public Iterable<String> keys(MqOutboxPO po) {
            return List.of("traceparent", "tracestate");
        }

        @Override
        public String get(MqOutboxPO po, String key) {
            return switch (key) {
                case "traceparent" -> po.getTraceParent();
                case "tracestate" -> po.getTraceState();
                default -> null;
            };
        }
    };
    private static final long MAX_DELAY_SECONDS = 2 * 60 * 60L;
    @Resource private RocketMQTemplate rocketMQTemplate;
    @Resource private OutboxRepository repository;

    public void dispatch(String messageId) {
        MqOutboxPO po = repository.findById(messageId);
        if (po == null || "SENT".equals(po.getStatus())) return;
        // 从 root 提取，缺失或非法上下文不能继承扫描任务、上一条消息的 Span。
        Context messageContext = W3CTraceContextPropagator.getInstance()
                .extract(Context.root(), po, TRACE_GETTER);
        try (Scope scope = messageContext.makeCurrent()) {
            try {
                // Agent 创建 PRODUCER Span，并向 RocketMQ 原生消息注入发送上下文。
                send(po);
            } catch (Exception e) {
                repository.markRetry(messageId, Instant.now().getEpochSecond() + backoff(po.getRetryCount()), e.getMessage());
                log.warn("groupbuy outbox dispatch failed messageId={}", messageId, e);
            }
        }
    }

    public int dispatchDue(int limit) {
        java.util.List<MqOutboxPO> records = repository.findPending(Instant.now().getEpochSecond(), limit);
        records.forEach(record -> dispatch(record.getMessageId()));
        return records.size();
    }

    private void send(MqOutboxPO po) {
        long now = Instant.now().getEpochSecond();
        long delay = po.getDeliverAt() == null ? 0 : Math.max(0, po.getDeliverAt() - now);
        if (delay > MAX_DELAY_SECONDS) {
            repository.markRetry(po.getMessageId(), now + 300, "deliver_at exceeds RocketMQ max delay");
            log.debug("event=groupbuy.outbox.delivery_deferred messageId={}", po.getMessageId());
            return;
        }
        Message<String> message = MessageBuilder.withPayload(po.getPayloadJson())
                .setHeader(RocketMQHeaders.KEYS, po.getMessageId())
                .setHeader("messageId", po.getMessageId())
                .setHeader("source", po.getSourceService())
                .setHeader("businessKey", po.getBusinessKey()).build();
        String destination = po.getTopic() + (po.getTag() == null ? "" : ":" + po.getTag());
        int level = delay == 0 ? 0 : delayLevel(delay);
        SendResult result = level == 0
                ? rocketMQTemplate.syncSend(destination, message, 3000)
                : rocketMQTemplate.syncSend(destination, message, 3000, level);
        if (result == null || result.getSendStatus() != SendStatus.SEND_OK) {
            throw new IllegalStateException("RocketMQ 未确认发送: " + (result == null ? null : result.getSendStatus()));
        }
        repository.markSent(po.getMessageId());
        log.debug("event=groupbuy.outbox.sent messageId={} topic={} tag={}", po.getMessageId(), po.getTopic(), po.getTag());
    }

    private long backoff(Integer retry) {
        int value = retry == null ? 0 : retry;
        return value == 0 ? 5 : value == 1 ? 30 : value == 2 ? 60 : value == 3 ? 300 : 600;
    }

    private int delayLevel(long seconds) {
        long[] levels = {1,5,10,30,60,120,180,240,300,360,420,480,540,600,1200,1800,3600,7200};
        for (int i=0; i<levels.length; i++) if (seconds <= levels[i]) return i + 1;
        return 18;
    }
}
