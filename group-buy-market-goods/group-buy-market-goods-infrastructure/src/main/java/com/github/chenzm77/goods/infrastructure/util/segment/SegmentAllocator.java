package com.github.chenzm77.goods.infrastructure.util.segment;

import com.github.chenzm77.goods.infrastructure.dao.mapper.IdSegmentMapper;
import com.github.chenzm77.goods.infrastructure.dao.po.IdSegmentPO;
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
        IdSegmentPO po = idSegmentMapper.selectByBizTagForUpdate(bizTag);
        if (po == null) throw new IllegalArgumentException("unknown id segment bizTag: " + bizTag);
        if (po.getMaxId() == null || po.getMaxId() < 0 || po.getStep() == null || po.getStep() <= 0) {
            throw new IllegalStateException("invalid id segment config for bizTag: " + bizTag);
        }
        long oldMaxId = po.getMaxId();
        long step = po.getStep().longValue();
        if (oldMaxId >= Long.MAX_VALUE - step) throw new IllegalStateException("id segment exhausted: " + bizTag);
        long newMaxId = oldMaxId + step;
        if (idSegmentMapper.updateMaxId(bizTag, oldMaxId, newMaxId) != 1) {
            throw new IllegalStateException("failed to allocate id segment: " + bizTag);
        }
        return new Segment(oldMaxId + 1, newMaxId);
    }
}
