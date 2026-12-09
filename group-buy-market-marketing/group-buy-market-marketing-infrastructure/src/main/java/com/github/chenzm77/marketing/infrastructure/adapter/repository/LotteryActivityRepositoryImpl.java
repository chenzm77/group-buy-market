package com.github.chenzm77.marketing.infrastructure.adapter.repository;

import com.github.chenzm77.marketing.domain.lottery.model.aggregate.LotteryActivity;
import com.github.chenzm77.marketing.domain.lottery.repository.LotteryActivityRepository;
import com.github.chenzm77.marketing.infrastructure.dao.mapper.MarketingMapper;
import com.github.chenzm77.marketing.infrastructure.dao.po.LotteryActivityPO;
import com.github.chenzm77.marketing.infrastructure.util.segment.SegmentBizTag;
import com.github.chenzm77.marketing.infrastructure.util.segment.SegmentIdGenerator;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;

@Repository
public class LotteryActivityRepositoryImpl implements LotteryActivityRepository {

    @Resource
    private MarketingMapper mapper;

    @Resource
    private SegmentIdGenerator idGenerator;

    @Override
    public LotteryActivity findById(Long activityId) {
        return toEntity(mapper.selectLotteryActivityById(activityId));
    }

    private LotteryActivity toEntity(LotteryActivityPO p) {
        if (p == null) return null;
        return LotteryActivity.builder()
                .activityId(p.getActivityId()).name(p.getName()).startTime(p.getStartTime())
                .endTime(p.getEndTime()).status(p.getStatus()).dailyDrawLimit(p.getDailyDrawLimit())
                .totalDrawLimit(p.getTotalDrawLimit())
                .version(p.getVersion()).createTime(p.getCreateTime()).updateTime(p.getUpdateTime())
                .build();
    }

    @Override
    public void save(LotteryActivity activity) {
        if (activity.getActivityId() == null) {
            activity.setActivityId(idGenerator.nextId(SegmentBizTag.LOTTERY_ACTIVITY));
            mapper.insertLotteryActivity(toPO(activity));
        } else {
            mapper.updateLotteryActivity(toPO(activity));
        }
    }

    private LotteryActivityPO toPO(LotteryActivity a) {
        return LotteryActivityPO.builder()
                .activityId(a.getActivityId()).name(a.getName()).startTime(a.getStartTime())
                .endTime(a.getEndTime()).status(a.getStatus()).dailyDrawLimit(a.getDailyDrawLimit())
                .totalDrawLimit(a.getTotalDrawLimit())
                .version(a.getVersion()).createTime(a.getCreateTime()).updateTime(a.getUpdateTime())
                .build();
    }

    @Override
    public LotteryActivity findForDraw(Long activityId) {
        return toEntity(mapper.selectLotteryActivityForShare(activityId));
    }

    @Override
    public LotteryActivity findCurrentOrNext(long now) {
        return toEntity(mapper.selectCurrentOrNextActivity(now));
    }

    @Override
    public void markHomepageChanged() {
        if (mapper.advanceHomepageRevision() != 1) throw new IllegalStateException("缺少首页转盘配置行");
    }

    @Override
    public boolean overlapsPublished(long start, long end) {
        return mapper.hasOverlappingActivity(start, end);
    }

    @Override
    public Long pendingHomepageRevision() {
        return mapper.selectPendingHomepageRevision();
    }

    @Override
    public void acknowledgeInvalidation(long revision) {
        mapper.acknowledgeHomepageInvalidation(revision);
    }
}
