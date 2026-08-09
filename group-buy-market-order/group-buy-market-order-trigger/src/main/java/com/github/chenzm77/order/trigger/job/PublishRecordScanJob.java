package com.github.chenzm77.order.trigger.job;

import com.github.chenzm77.order.infrastructure.adapter.publish.MqPublishRecordStore;
import com.github.chenzm77.order.infrastructure.adapter.publish.ReliableMessagePublisher;
import com.github.chenzm77.order.infrastructure.dao.po.MqPublishRecordPO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.time.Instant;
import java.util.List;

/**
 * v2.1：mq_publish_record 对账扫描。
 * 定期重发"发送后未确认"的 INIT/FAILED 发布记录（60 秒宽限期后），以原 payload 重发；
 * 消费端靠业务状态机/CAS 与 mq_consume_log 幂等兜底，不会重复产生业务效果。
 */
@Slf4j
@Component
public class PublishRecordScanJob {

    /** 宽限期：发送后超过 60 秒仍未 CONFIRMED 才视为可疑重发 */
    private static final long GRACE_SECONDS = 60;

    @Resource
    private MqPublishRecordStore store;

    @Resource
    private ReliableMessagePublisher reliableMessagePublisher;

    @Scheduled(fixedDelay = 60_000)
    public void republishPending() {
        try {
            long before = Instant.now().getEpochSecond() - GRACE_SECONDS;
            List<MqPublishRecordPO> pending = store.findPendingForRetry(before, 100);
            for (MqPublishRecordPO record : pending) {
                try {
                    reliableMessagePublisher.republish(record);
                    log.info("publish record republished messageId={} topic={} tag={}",
                            record.getMessageId(), record.getTopic(), record.getTag());
                } catch (Exception e) {
                    log.warn("publish record republish failed messageId={}", record.getMessageId(), e);
                }
            }
        } catch (Exception e) {
            log.error("publish record scan failed", e);
        }
    }
}
