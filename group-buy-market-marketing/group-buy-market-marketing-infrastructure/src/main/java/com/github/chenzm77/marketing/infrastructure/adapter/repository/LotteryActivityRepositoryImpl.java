package com.github.chenzm77.marketing.infrastructure.adapter.repository;

import com.github.chenzm77.marketing.domain.lottery.model.aggregate.LotteryActivity;
import com.github.chenzm77.marketing.domain.lottery.repository.LotteryActivityRepository;
import com.github.chenzm77.marketing.infrastructure.dao.mapper.MarketingMapper;
import com.github.chenzm77.marketing.infrastructure.dao.po.LotteryActivityPO;
import org.springframework.stereotype.Repository;

import javax.annotation.Resource;

@Repository
public class LotteryActivityRepositoryImpl implements LotteryActivityRepository {

    @Resource
    private MarketingMapper mapper;

    @Override
    public LotteryActivity findById(Long activityId) {
        LotteryActivityPO p = mapper.selectLotteryActivityById(activityId);
        if (p == null) return null;
        return LotteryActivity.builder()
                .activityId(p.getActivityId()).name(p.getName()).startTime(p.getStartTime())
                .endTime(p.getEndTime()).status(p.getStatus()).dailyDrawLimit(p.getDailyDrawLimit())
                .totalDrawLimit(p.getTotalDrawLimit()).eligibilityRuleJson(p.getEligibilityRuleJson())
                .version(p.getVersion()).createTime(p.getCreateTime()).updateTime(p.getUpdateTime())
                .build();
    }

    @Override
    public void save(LotteryActivity activity) {
        if (activity.getActivityId() == null) {
            mapper.insertLotteryActivity(toPO(activity));
        } else {
            mapper.updateLotteryActivity(toPO(activity));
        }
    }

    private LotteryActivityPO toPO(LotteryActivity a) {
        return LotteryActivityPO.builder()
                .activityId(a.getActivityId()).name(a.getName()).startTime(a.getStartTime())
                .endTime(a.getEndTime()).status(a.getStatus()).dailyDrawLimit(a.getDailyDrawLimit())
                .totalDrawLimit(a.getTotalDrawLimit()).eligibilityRuleJson(a.getEligibilityRuleJson())
                .version(a.getVersion()).createTime(a.getCreateTime()).updateTime(a.getUpdateTime())
                .build();
    }
}
