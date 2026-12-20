package com.github.chenzm77.groupbuy.infrastructure.adapter.repository;

import com.github.chenzm77.groupbuy.app.port.ActivityStats;
import com.github.chenzm77.groupbuy.app.port.ActivityStatsRepository;
import com.github.chenzm77.groupbuy.infrastructure.dao.mapper.ActivityStatsMapper;
import com.github.chenzm77.groupbuy.infrastructure.dao.po.ActivityStatsPO;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;
@Repository
public class ActivityStatsRepositoryImpl implements ActivityStatsRepository {

    @Resource
    private ActivityStatsMapper activityStatsMapper;

    @Override
    public ActivityStats queryByActivityId(Long activityId) {
        ActivityStatsPO po = activityStatsMapper.selectByActivityId(activityId);
        if (po == null) {
            return null;
        }
        return ActivityStats.builder()
                .activityId(po.getActivityId())
                .spuId(po.getSpuId())
                .successTeamCount(po.getSuccessTeamCount())
                .activeTeamCount(po.getActiveTeamCount())
                .successMemberCount(po.getSuccessMemberCount())
                .joinedMemberCount(po.getJoinedMemberCount())
                .build();
    }

    @Override
    public void stageMemberConfirmed(Long teamId, Long activityId, Long spuId, boolean opened) {
        activityStatsMapper.stage(teamId, activityId, spuId, opened ? 1 : 0, 1, 0, 0);
    }

    @Override
    public void stageTeamSucceeded(Long teamId, Long activityId, Long spuId, int teamSize) {
        activityStatsMapper.stage(teamId, activityId, spuId, -1, 0, 1, teamSize);
    }

    @Override
    public void stageTeamExpired(Long teamId, Long activityId, Long spuId) {
        activityStatsMapper.stage(teamId, activityId, spuId, -1, 0, 0, 0);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int flushPending(int limit) {
        // SKIP LOCKED 允许多实例分批处理。只锁选中的行，避免范围锁阻塞新团写入。
        var ids = activityStatsMapper.lockPending(limit);
        if (ids.isEmpty()) return 0;
        activityStatsMapper.mergePending(ids);
        if (activityStatsMapper.deletePending(ids) != ids.size()) {
            throw new IllegalStateException("拼团统计归并行数不匹配");
        }
        return ids.size();
    }
}
