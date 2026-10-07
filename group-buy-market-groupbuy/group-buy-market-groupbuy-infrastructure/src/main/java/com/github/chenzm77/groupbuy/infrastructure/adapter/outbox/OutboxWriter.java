package com.github.chenzm77.groupbuy.infrastructure.adapter.outbox;

import com.alibaba.fastjson.JSON;
import com.github.chenzm77.groupbuy.infrastructure.dao.po.MqOutboxPO;
import com.github.chenzm77.groupbuy.types.common.Constants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import jakarta.annotation.Resource;
import java.time.Instant;
import java.util.UUID;

/**
 * Outbox 消息写入器：职责只有两项——
 * 1. 把 payload 序列化并插入 mq_outbox(PENDING)；
 * 2. 当前事务提交后触发一次 dispatcher.dispatch(messageId)。
 *
 * 约束：
 * - 当前存在 Spring 事务时，Outbox INSERT 自动加入同一个数据源事务；回滚时绝不能发送。
 * - afterCommit 发送失败只记日志，不影响已提交的业务；扫描任务负责补发。
 * - 当前没有事务时，INSERT 提交后可立即 dispatch。
 * - dedup_key 唯一键冲突按"已发布过"幂等跳过。
 * schemaVersion 按 Tag 与 contracts/mq 当前目标版本保持一致。
 */
@Slf4j
@Component
public class OutboxWriter {

    public static final String SOURCE_SERVICE = "groupbuy";

    @Resource
    private OutboxRepository repository;
    @Resource
    private OutboxDispatcher dispatcher;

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
        MqOutboxPO record = MqOutboxPO.builder()
                .messageId(messageId).messageType(tag).schemaVersion(schemaVersion(tag))
                .topic(topic).tag(tag).sourceService(SOURCE_SERVICE)
                .businessKey(businessKey).dedupKey(dedupKey).shardingKey(shardingKey)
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

    /** 与 contracts/mq 当前目标版本保持一致：延时关团命令为 v1，其余为 v2。 */
    private int schemaVersion(String tag) {
        return Constants.MqTag.CLOSE_EXPIRED_TEAM.equals(tag) ? 1 : 2;
    }
}
