package com.github.chenzm77.groupbuy.infrastructure.adapter.repository;

import com.github.chenzm77.groupbuy.domain.activity.model.ActivityStats;
import com.github.chenzm77.groupbuy.domain.activity.repository.ActivityStatsRepository;
import com.github.chenzm77.groupbuy.infrastructure.dao.ActivityStatsMapper;
import com.github.chenzm77.groupbuy.infrastructure.dao.po.ActivityStatsPO;
import org.springframework.stereotype.Repository;

import javax.annotation.Resource;
import java.time.Instant;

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
    public boolean tryRecordProjectionEvent(String eventType, String businessId) {
        return activityStatsMapper.insertProjectionEvent(
                eventType, businessId, Instant.now().getEpochSecond()) == 1;
    }

    @Override
    public void initIfAbsent(Long activityId, Long spuId) {
        ActivityStatsPO po = new ActivityStatsPO();
        po.setActivityId(activityId);
        po.setSpuId(spuId);
        activityStatsMapper.insertOrIgnore(po);
    }

    @Override
    public void increaseActiveTeam(Long activityId) {
        activityStatsMapper.increaseActiveTeam(activityId);
    }

    @Override
    public void increaseJoinedMember(Long activityId) {
        activityStatsMapper.increaseJoinedMember(activityId);
    }

    @Override
    public void markTeamSuccess(Long activityId, Integer teamSize) {
        activityStatsMapper.markTeamSuccess(activityId, teamSize);
    }

    @Override
    public void decreaseActiveTeam(Long activityId) {
        activityStatsMapper.decreaseActiveTeam(activityId);
    }
}
