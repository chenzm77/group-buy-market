package com.github.chenzm77.order.infrastructure.adapter.publish;

import com.github.chenzm77.order.infrastructure.dao.MqPublishRecordMapper;
import com.github.chenzm77.order.infrastructure.dao.po.MqPublishRecordPO;
import org.springframework.stereotype.Repository;

import javax.annotation.Resource;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

/**
 * mq_publish_record 数据访问（order 服务生产可靠账本）。
 * 表结构见 docs/sql/v2.1/V214__mq_reliability_tables.sql。
 */
@Repository
public class MqPublishRecordStore {

    @Resource
    private MqPublishRecordMapper mapper;

    public void insertInit(String messageId, String messageType, String topic, String tag,
                           String businessKey, String payloadJson) {
        long now = Instant.now().getEpochSecond();
        mapper.insert(MqPublishRecordPO.builder()
                .messageId(messageId).messageType(messageType).schemaVersion(1)
                .topic(topic).tag(tag).businessKey(businessKey).payloadJson(payloadJson)
                .publishStatus(MqPublishStatus.INIT).retryCount(0)
                .createTime(now).updateTime(now)
                .build());
    }

    public void markConfirmed(String messageId) {
        mapper.updateStatus(messageId, MqPublishStatus.INIT, MqPublishStatus.CONFIRMED, null, now());
    }

    public void markFailed(String messageId, String error) {
        mapper.updateStatus(messageId, MqPublishStatus.INIT, MqPublishStatus.FAILED, error, now());
    }

    public List<MqPublishRecordPO> findPendingForRetry(long beforeRetryTime, int limit) {
        return mapper.selectPending(Arrays.asList(MqPublishStatus.INIT, MqPublishStatus.FAILED),
                beforeRetryTime, limit);
    }

    public MqPublishRecordPO findByMessageId(String messageId) {
        return mapper.selectByMessageId(messageId);
    }

    private long now() {
        return Instant.now().getEpochSecond();
    }
}
