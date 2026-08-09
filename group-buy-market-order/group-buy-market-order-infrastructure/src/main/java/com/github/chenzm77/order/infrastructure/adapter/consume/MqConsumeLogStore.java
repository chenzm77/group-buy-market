package com.github.chenzm77.order.infrastructure.adapter.consume;

import com.github.chenzm77.order.infrastructure.dao.MqConsumeLogMapper;
import com.github.chenzm77.order.infrastructure.dao.po.MqConsumeLogPO;
import org.springframework.stereotype.Repository;

import javax.annotation.Resource;
import java.time.Instant;

/**
 * mq_consume_log 数据访问（order 服务消费幂等）。
 * 唯一键 (consumer_group, message_id)。表结构见 docs/sql/v2.1/V214__mq_reliability_tables.sql。
 */
@Repository
public class MqConsumeLogStore {

    @Resource
    private MqConsumeLogMapper mapper;

    public MqConsumeLogPO findByGroupAndMessageId(String consumerGroup, String messageId) {
        return mapper.selectByGroupAndMessageId(consumerGroup, messageId);
    }

    /** 幂等入口：INSERT IGNORE，唯一键冲突返回 0 */
    public int insertReceived(String consumerGroup, String messageId, String messageType) {
        long now = Instant.now().getEpochSecond();
        return mapper.insertIgnore(MqConsumeLogPO.builder()
                .consumerGroup(consumerGroup).messageId(messageId).messageType(messageType)
                .consumeStatus(MqConsumeStatus.RECEIVED)
                .createTime(now).updateTime(now)
                .build());
    }

    public int updateStatus(Long id, String fromStatus, String toStatus, String lastError) {
        return mapper.updateStatus(id, fromStatus, toStatus, lastError, Instant.now().getEpochSecond());
    }
}
