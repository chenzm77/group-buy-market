package com.github.chenzm77.user.infrastructure.util.segment;

import com.github.chenzm77.user.infrastructure.dao.mapper.IdSegmentMapper;
import com.github.chenzm77.user.infrastructure.dao.po.IdSegmentPO;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;

@Component
public class SegmentAllocator {

    @Resource
    private IdSegmentMapper idSegmentMapper;

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public Segment allocate(String bizTag) {
        IdSegmentPO segmentPO = idSegmentMapper.selectByBizTagForUpdate(bizTag);
        if (segmentPO == null) {
            throw new IllegalArgumentException("unknown id segment bizTag: " + bizTag);
        }
        if (segmentPO.getMaxId() == null || segmentPO.getMaxId() < 0) {
            throw new IllegalStateException("invalid maxId for bizTag: " + bizTag);
        }
        if (segmentPO.getStep() == null || segmentPO.getStep() <= 0) {
            throw new IllegalStateException("invalid step for bizTag: " + bizTag);
        }

        long oldMaxId = segmentPO.getMaxId();
        long step = segmentPO.getStep().longValue();
        if (oldMaxId >= Long.MAX_VALUE - step) {
            throw new IllegalStateException("id segment exhausted for bizTag: " + bizTag);
        }

        long newMaxId = oldMaxId + step;
        int updated = idSegmentMapper.updateMaxId(bizTag, oldMaxId, newMaxId);
        if (updated != 1) {
            throw new IllegalStateException("failed to allocate id segment for bizTag: " + bizTag);
        }
        return new Segment(oldMaxId + 1, newMaxId);
    }
}