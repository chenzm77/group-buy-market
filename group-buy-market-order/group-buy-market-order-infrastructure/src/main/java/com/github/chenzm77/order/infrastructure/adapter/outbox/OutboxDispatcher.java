package com.github.chenzm77.order.infrastructure.adapter.outbox;

import com.github.chenzm77.order.infrastructure.dao.po.MqOutboxPO;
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

/**
 * Outbox 派发器：按 messageId 或批量读取到期 PENDING 记录，同步发送并检查 Broker ACK。
 * 发送成功才标记 SENT；失败保持 PENDING，累加 retry_count 并推进 next_retry_time。
 * 同一 messageId 被多实例同时发送是允许的，消费者必须业务幂等，不做分布式锁。
 *
 * 延时：根据 deliver_at - now 计算剩余时间并映射到合法 RocketMQ delay level（不早于目标时间）；
 * 目标时间已到立即发送；超过 RocketMQ 最大延时（2h）时暂不发送，延后重扫。
 */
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

    public static final String HEADER_MESSAGE_ID = "messageId";
    public static final String HEADER_SOURCE = "source";
    public static final String HEADER_BUSINESS_KEY = "businessKey";
    public static final String HEADER_SHARDING_KEY = "shardingKey";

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

    /** RocketMQ 默认 18 级延时最大 2h */
    private static final long MAX_DELAY_SECONDS = 2 * 60 * 60L;
    /** deliver_at 超出 2h 时延后重扫的间隔 */
    private static final long RESCAN_SECONDS = 300L;
    private static final long SEND_TIMEOUT_MS = 3000L;

    @Resource
    private RocketMQTemplate rocketMQTemplate;

    @Resource
    private OutboxRepository outboxRepository;

    /** afterCommit / 立即派发入口：单条按 messageId 投递 */
    public void dispatch(String messageId) {
        MqOutboxPO po = outboxRepository.findById(messageId);
        if (po == null || OutboxStatus.SENT.equals(po.getStatus())) {
            return;
        }
        // 从 root 提取，避免继承扫描任务或上一条消息的 Span。
        // 缺失、非法 traceparent 会得到无父 Span 的上下文，不能阻止正常投递。
        Context messageContext = W3CTraceContextPropagator.getInstance()
                .extract(Context.root(), po, TRACE_GETTER);
        try (Scope scope = messageContext.makeCurrent()) {
            try {
                // Agent 在 RocketMQ 客户端创建 PRODUCER Span，并注入该发送 Span 的上下文。
                send(po);
            } catch (Exception e) {
                long nextRetry = Instant.now().getEpochSecond() + backoffSeconds(po.getRetryCount());
                outboxRepository.markRetry(po.getMessageId(), nextRetry, e.getMessage());
                log.warn("outbox dispatch failed, messageId={} topic={} tag={} retryCount={}",
                        po.getMessageId(), po.getTopic(), po.getTag(), po.getRetryCount(), e);
            }
        }
    }

    /** 扫描任务：派发一批到期 PENDING 记录，返回处理条数 */
    public int dispatchDue(int limit) {
        long now = Instant.now().getEpochSecond();
        List<MqOutboxPO> pending = outboxRepository.findPendingForDispatch(now, limit);
        for (MqOutboxPO po : pending) {
            dispatch(po.getMessageId());
        }
        return pending.size();
    }

    private void send(MqOutboxPO po) {
        long now = Instant.now().getEpochSecond();
        long delaySeconds = 0;
        if (po.getDeliverAt() != null) {
            delaySeconds = po.getDeliverAt() - now;
            if (delaySeconds < 0) {
                delaySeconds = 0; // 目标时间已到，立即投递
            }
        }
        if (delaySeconds > MAX_DELAY_SECONDS) {
            // 超过 RocketMQ 最大延时：本次不发送，延后重扫（避免提前投递）
            outboxRepository.markRetry(po.getMessageId(), now + RESCAN_SECONDS,
                    "deliver_at exceeds max delay, deferred");
            return;
        }

        MessageBuilder builder = MessageBuilder
                .withPayload(po.getPayloadJson())
                .setHeader(RocketMQHeaders.KEYS, po.getMessageId())
                .setHeader(HEADER_MESSAGE_ID, po.getMessageId())
                .setHeader(HEADER_SOURCE, po.getSourceService())
                .setHeader(HEADER_BUSINESS_KEY, po.getBusinessKey());
        if (po.getShardingKey() != null) {
            builder.setHeader(HEADER_SHARDING_KEY, po.getShardingKey());
        }
        Message<String> message = builder.build();

        String destination = (po.getTag() == null || po.getTag().isEmpty())
                ? po.getTopic() : po.getTopic() + ":" + po.getTag();
        int delayLevel = delaySeconds == 0 ? 0 : toDelayLevel(delaySeconds);

        SendResult result = (delayLevel > 0)
                ? rocketMQTemplate.syncSend(destination, message, SEND_TIMEOUT_MS, delayLevel)
                : rocketMQTemplate.syncSend(destination, message, SEND_TIMEOUT_MS);

        if (result == null || result.getSendStatus() != SendStatus.SEND_OK) {
            throw new IllegalStateException("RocketMQ 未确认发送: " + (result == null ? null : result.getSendStatus()));
        }
        outboxRepository.markSent(po.getMessageId());
        log.info("outbox sent messageId={} topic={} tag={} delayLevel={}",
                    po.getMessageId(), po.getTopic(), po.getTag(), delayLevel);
    }

    /** 简单有上限的退避：5s、30s、1m、5m、10m */
    private long backoffSeconds(int retryCount) {
        switch (retryCount) {
            case 0:
                return 5L;
            case 1:
                return 30L;
            case 2:
                return 60L;
            case 3:
                return 5 * 60L;
            default:
                return 10 * 60L;
        }
    }

    /**
     * RocketMQ 默认 18 级延时：1s 5s 10s 30s 1m 2m 3m 4m 5m 6m 7m 8m 9m 10m 20m 30m 1h 2h。
     * 把业务秒数向上取整到不小于它的最近档位，保证不提前触发；消费端再以 deadlineAt/expectedStatus 为准。
     */
    private int toDelayLevel(long delaySeconds) {
        if (delaySeconds <= 1) return 1;
        if (delaySeconds <= 5) return 2;
        if (delaySeconds <= 10) return 3;
        if (delaySeconds <= 30) return 4;
        if (delaySeconds <= 60) return 5;
        if (delaySeconds <= 2 * 60) return 6;
        if (delaySeconds <= 3 * 60) return 7;
        if (delaySeconds <= 4 * 60) return 8;
        if (delaySeconds <= 5 * 60) return 9;
        if (delaySeconds <= 6 * 60) return 10;
        if (delaySeconds <= 7 * 60) return 11;
        if (delaySeconds <= 8 * 60) return 12;
        if (delaySeconds <= 9 * 60) return 13;
        if (delaySeconds <= 10 * 60) return 14;
        if (delaySeconds <= 20 * 60) return 15;
        if (delaySeconds <= 30 * 60) return 16;
        if (delaySeconds <= 60 * 60) return 17;
        return 18;
    }
}
