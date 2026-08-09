package com.github.chenzm77.order.infrastructure.adapter.publish;

import com.alibaba.fastjson.JSON;
import com.github.chenzm77.order.infrastructure.dao.po.MqPublishRecordPO;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.UUID;

/**
 * v2.1：可靠发布（mq_publish_record 账本 + 扫描修复）。
 *
 * 语义（MQ 全景 §8.1）：
 *  - 发送前写 INIT 发布记录（同本地事务可绑定关键消息）；
 *  - convertAndSend 成功后标记 CONFIRMED，失败标记 FAILED；
 *  - 账本写入失败不阻断发送（best-effort）；
 *  - 定时对账扫描 INIT/FAILED 记录以原 messageId 重发（消费端业务 CAS/消费日志幂等兜底）。
 *
 * 说明：当前仍是"事务内裸 convertAndSend"（C14 遗留），下一步应切到
 * sendMessageInTransaction + TransactionListener 回查（见 coding 文档 §6-D）。
 */
@Slf4j
@Component
public class ReliableMessagePublisher {

    @Resource
    private RocketMQTemplate rocketMQTemplate;

    @Resource
    private MqPublishRecordStore store;

    /** 记录账本后发送；messageType 与 tag 一致（契约）；businessKey 可选（用于排查）。 */
    public void publish(String topic, String tag, Object payload, String businessKey) {
        String messageId = UUID.randomUUID().toString().replace("-", "");
        try {
            store.insertInit(messageId, tag, topic, tag, businessKey, JSON.toJSONString(payload));
        } catch (Exception e) {
            log.warn("publish record insert failed, continue send. topic={} tag={}", topic, tag, e);
        }
        try {
            rocketMQTemplate.convertAndSend(topic + ":" + tag, payload);
            try {
                store.markConfirmed(messageId);
            } catch (Exception e) {
                log.warn("publish record confirm failed. messageId={}", messageId, e);
            }
        } catch (Exception e) {
            try {
                store.markFailed(messageId, e.getMessage());
            } catch (Exception e2) {
                log.warn("publish record fail failed. messageId={}", messageId, e2);
            }
            throw e;
        }
    }

    /** 对账扫描重发：以原 payload 重发，成功后标记 CONFIRMED（原 messageId 不换） */
    public void republish(MqPublishRecordPO record) {
        try {
            Object payload = JSON.parseObject(record.getPayloadJson());
            rocketMQTemplate.convertAndSend(record.getTopic() + ":" + record.getTag(), payload);
            store.markConfirmed(record.getMessageId());
        } catch (Exception e) {
            store.markFailed(record.getMessageId(), e.getMessage());
            throw e;
        }
    }
}
