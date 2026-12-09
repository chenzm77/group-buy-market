package com.github.chenzm77.marketing.domain.lottery.repository;

import java.time.LocalDate;
import com.github.chenzm77.marketing.domain.lottery.model.aggregate.DrawRecord;
import com.github.chenzm77.marketing.domain.lottery.model.aggregate.LotteryActivity;

public interface DrawRecordRepository {

    DrawRecord findByRequestId(long activityId, long userId, String requestId);

    void save(DrawRecord record);

    void lockParticipation(long activityId, long userId, LocalDate day);
    boolean consumeDraw(LotteryActivity activity, long userId, LocalDate day);
    int remainingDraws(LotteryActivity activity, long userId, LocalDate day);
}
