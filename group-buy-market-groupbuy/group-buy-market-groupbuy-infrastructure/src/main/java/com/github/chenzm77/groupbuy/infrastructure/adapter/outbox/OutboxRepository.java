package com.github.chenzm77.groupbuy.infrastructure.adapter.outbox;

import com.github.chenzm77.groupbuy.infrastructure.dao.mapper.MqOutboxMapper;
import com.github.chenzm77.groupbuy.infrastructure.dao.po.MqOutboxPO;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;
import java.time.Instant;
import java.util.List;

@Repository
public class OutboxRepository {
    @Resource
    private MqOutboxMapper mapper;

    public void insert(MqOutboxPO po) { mapper.insert(po); }
    public MqOutboxPO findById(String messageId) { return mapper.selectByMessageId(messageId); }
    public List<MqOutboxPO> findPending(long now, int limit) { return mapper.selectPending(now, limit); }
    public int markSent(String id) {
        long now = Instant.now().getEpochSecond();
        return mapper.updateToSent(id, now, now);
    }
    public int markRetry(String id, long nextRetry, String error) {
        String value = error != null && error.length() > 1000 ? error.substring(0, 1000) : error;
        return mapper.updateRetry(id, nextRetry, value, Instant.now().getEpochSecond());
    }
}
