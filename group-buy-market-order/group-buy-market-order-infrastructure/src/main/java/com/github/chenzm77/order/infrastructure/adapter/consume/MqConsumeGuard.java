package com.github.chenzm77.order.infrastructure.adapter.consume;

import com.github.chenzm77.order.infrastructure.dao.po.MqConsumeLogPO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * mq_consume_log 消费幂等守卫（order 服务）。
 * 语义（MQ 全景 §8.2）：唯一键 (consumer_group, message_id)；SUCCESS 直接跳过；
 * 首次插入 RECEIVED；业务处理成功后标记 SUCCESS；永久错误标记 DEAD，可重试错误标记 RETRYABLE_FAILED。
 * 业务状态机/CAS 幂等仍然保留，消费日志不替代业务唯一键。
 */
@Slf4j
@Component
public class MqConsumeGuard {

    @Resource
    private MqConsumeLogStore store;

    /**
     * 获取处理权：true=应继续处理；false=该消息已 SUCCESS，幂等跳过。
     */
    public boolean tryConsume(String consumerGroup, String messageId, String messageType) {
        MqConsumeLogPO existing = store.findByGroupAndMessageId(consumerGroup, messageId);
        if (existing != null) {
            return !MqConsumeStatus.SUCCESS.equals(existing.getConsumeStatus());
        }
        int inserted = store.insertReceived(consumerGroup, messageId, messageType);
        if (inserted == 0) {
            // 并发竞争：他人已插入；若其已 SUCCESS 则跳过
            MqConsumeLogPO winner = store.findByGroupAndMessageId(consumerGroup, messageId);
            return winner == null || !MqConsumeStatus.SUCCESS.equals(winner.getConsumeStatus());
        }
        return true;
    }

    /** 业务成功：RECEIVED/PROCESSING → SUCCESS */
    public void markSuccess(String consumerGroup, String messageId) {
        MqConsumeLogPO log = store.findByGroupAndMessageId(consumerGroup, messageId);
        if (log == null) {
            return;
        }
        if (!MqConsumeStatus.SUCCESS.equals(log.getConsumeStatus())) {
            store.updateStatus(log.getId(), log.getConsumeStatus(), MqConsumeStatus.SUCCESS, null);
        }
    }

    /** 标记失败：RETRYABLE_FAILED 或 DEAD */
    public void markFailed(String consumerGroup, String messageId, String status, String error) {
        MqConsumeLogPO log = store.findByGroupAndMessageId(consumerGroup, messageId);
        if (log == null) {
            return;
        }
        if (!MqConsumeStatus.SUCCESS.equals(log.getConsumeStatus())) {
            store.updateStatus(log.getId(), log.getConsumeStatus(), status, error);
        }
    }
}
