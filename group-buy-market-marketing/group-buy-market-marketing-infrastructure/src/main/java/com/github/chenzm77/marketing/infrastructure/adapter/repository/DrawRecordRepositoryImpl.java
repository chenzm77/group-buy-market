package com.github.chenzm77.marketing.infrastructure.adapter.repository;

import java.time.LocalDate;
import com.github.chenzm77.marketing.domain.lottery.model.aggregate.DrawRecord;
import com.github.chenzm77.marketing.domain.lottery.model.aggregate.LotteryActivity;
import com.github.chenzm77.marketing.domain.lottery.repository.DrawRecordRepository;
import com.github.chenzm77.marketing.infrastructure.dao.mapper.MarketingMapper;
import com.github.chenzm77.marketing.infrastructure.dao.po.DrawRecordPO;
import com.github.chenzm77.marketing.infrastructure.util.segment.SegmentBizTag;
import com.github.chenzm77.marketing.infrastructure.util.segment.SegmentIdGenerator;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;

@Repository
public class DrawRecordRepositoryImpl implements DrawRecordRepository {

    @Resource
    private MarketingMapper mapper;

    @Resource
    private SegmentIdGenerator idGenerator;

    @Override
    public DrawRecord findByRequestId(long activityId, long userId, String requestId) {
        DrawRecordPO p = mapper.selectDrawRecordByRequestId(activityId, userId, requestId);
        if (p == null) return null;
        return DrawRecord.builder()
                .drawId(p.getDrawId()).requestId(p.getRequestId()).activityId(p.getActivityId())
                .userId(p.getUserId()).prizeId(p.getPrizeId()).result(p.getResult())
                .randomValue(p.getRandomValue()).userCouponId(p.getUserCouponId())
                .createTime(p.getCreateTime()).build();
    }

    @Override
    public void save(DrawRecord record) {
        if (record.getDrawId() == null) {
            record.setDrawId(idGenerator.nextId(SegmentBizTag.DRAW_RECORD));
        }
        mapper.insertDrawRecord(toPO(record));
    }

    private DrawRecordPO toPO(DrawRecord r) {
        return DrawRecordPO.builder()
                .drawId(r.getDrawId()).requestId(r.getRequestId()).activityId(r.getActivityId())
                .userId(r.getUserId()).prizeId(r.getPrizeId()).result(r.getResult())
                .randomValue(r.getRandomValue()).userCouponId(r.getUserCouponId())
                .createTime(r.getCreateTime()).build();
    }

    @Override
    public void lockParticipation(long activityId, long userId, LocalDate day) {
        mapper.lockDrawQuota(activityId, userId, day);
    }

    @Override
    public boolean consumeDraw(LotteryActivity activity, long userId, LocalDate day) {
        return mapper.consumeDraw(activity.getActivityId(), userId, day,
                activity.getDailyDrawLimit(), activity.getTotalDrawLimit()) == 1;
    }

    @Override
    public int remainingDraws(LotteryActivity activity, long userId, LocalDate day) {
        Integer remaining = mapper.remainingDraws(activity.getActivityId(), userId, day,
                activity.getDailyDrawLimit(), activity.getTotalDrawLimit());
        return remaining == null ? Math.min(activity.getDailyDrawLimit(), activity.getTotalDrawLimit()) : remaining;
    }
}
