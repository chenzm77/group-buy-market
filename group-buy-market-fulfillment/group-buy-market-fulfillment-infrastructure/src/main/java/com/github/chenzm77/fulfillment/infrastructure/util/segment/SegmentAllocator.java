package com.github.chenzm77.fulfillment.infrastructure.util.segment;

import com.github.chenzm77.fulfillment.infrastructure.dao.mapper.IdSegmentMapper;
import com.github.chenzm77.fulfillment.infrastructure.dao.po.IdSegmentPO;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class SegmentAllocator {
    @Resource
    private IdSegmentMapper mapper;

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public Range allocate(String bizTag) {
        IdSegmentPO po = mapper.selectByBizTagForUpdate(bizTag);
        if (po == null) throw new IllegalArgumentException("unknown id segment bizTag: " + bizTag);
        if (po.getMaxId() == null || po.getMaxId() < 0 || po.getStep() == null || po.getStep() <= 0)
            throw new IllegalStateException("invalid id segment config: " + bizTag);
        long oldMax = po.getMaxId(), step = po.getStep().longValue();
        if (oldMax >= Long.MAX_VALUE - step) throw new IllegalStateException("id segment exhausted: " + bizTag);
        long newMax = oldMax + step;
        if (mapper.updateMaxId(bizTag, oldMax, newMax) != 1)
            throw new IllegalStateException("failed to allocate id segment: " + bizTag);
        return new Range(oldMax + 1, newMax);
    }

    static final class Range {
        private final AtomicLong cursor;
        private final long maxId;
        private final long threshold;
        private Range(long start, long maxId) {
            this.cursor = new AtomicLong(start);
            this.maxId = maxId;
            this.threshold = Math.max(1L, (maxId - start + 1) * 20L / 100L);
        }
        long nextId() {
            while (true) {
                long value = cursor.get();
                if (value > maxId) return -1L;
                if (cursor.compareAndSet(value, value + 1)) return value;
            }
        }
        boolean shouldPrefetch() {
            long next = cursor.get();
            return next <= maxId && maxId - next + 1 <= threshold;
        }
    }
}
