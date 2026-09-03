package com.github.chenzm77.marketing.infrastructure.adapter.repository;

import com.github.chenzm77.marketing.domain.lottery.model.aggregate.DrawRecord;
import com.github.chenzm77.marketing.domain.lottery.repository.DrawRecordRepository;
import com.github.chenzm77.marketing.infrastructure.dao.mapper.MarketingMapper;
import com.github.chenzm77.marketing.infrastructure.dao.po.DrawRecordPO;
import org.springframework.stereotype.Repository;

import javax.annotation.Resource;

@Repository
public class DrawRecordRepositoryImpl implements DrawRecordRepository {

    @Resource
    private MarketingMapper mapper;

    @Override
    public DrawRecord findByRequestId(String requestId) {
        DrawRecordPO p = mapper.selectDrawRecordByRequestId(requestId);
        if (p == null) return null;
        return DrawRecord.builder()
                .drawId(p.getDrawId()).requestId(p.getRequestId()).activityId(p.getActivityId())
                .userId(p.getUserId()).prizeId(p.getPrizeId()).result(p.getResult())
                .randomValue(p.getRandomValue()).userCouponId(p.getUserCouponId())
                .createTime(p.getCreateTime()).build();
    }

    @Override
    public void save(DrawRecord record) {
        mapper.insertDrawRecord(toPO(record));
    }

    private DrawRecordPO toPO(DrawRecord r) {
        return DrawRecordPO.builder()
                .drawId(r.getDrawId()).requestId(r.getRequestId()).activityId(r.getActivityId())
                .userId(r.getUserId()).prizeId(r.getPrizeId()).result(r.getResult())
                .randomValue(r.getRandomValue()).userCouponId(r.getUserCouponId())
                .createTime(r.getCreateTime()).build();
    }
}
