package com.github.chenzm77.order.infrastructure.adapter.outbox;

import com.github.chenzm77.order.infrastructure.dao.mapper.MqOutboxMapper;
import com.github.chenzm77.order.infrastructure.dao.po.MqOutboxPO;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;
import java.time.Instant;
import java.util.List;

/** mq_outbox 数据访问（order 服务事务性 Outbox） */
@Repository
public class OutboxRepository {

    @Resource
    private MqOutboxMapper mapper;

    /** 插入 Outbox；dedup_key 冲突由唯一索引抛 DuplicateKeyException，调用方按幂等处理 */
    public void insert(MqOutboxPO po) {
        mapper.insert(po);
    }

    public MqOutboxPO findById(String messageId) {
        return mapper.selectByMessageId(messageId);
    }

    /** 扫描到期 PENDING 记录，按 create_time 升序 */
    public List<MqOutboxPO> findPendingForDispatch(long now, int limit) {
        return mapper.selectPending(now, limit);
    }

    public int markSent(String messageId) {
        long now = Instant.now().getEpochSecond();
        return mapper.updateToSent(messageId, now, now);
    }

    /** 发送失败：保持 PENDING，累加重试次数并推进 next_retry_time */
    public int markRetry(String messageId, long nextRetryTime, String lastError) {
        return mapper.updateRetry(messageId, nextRetryTime, truncate(lastError), Instant.now().getEpochSecond());
    }

    private String truncate(String s) {
        if (s == null) {
            return null;
        }
        return s.length() > 1000 ? s.substring(0, 1000) : s;
    }
}
