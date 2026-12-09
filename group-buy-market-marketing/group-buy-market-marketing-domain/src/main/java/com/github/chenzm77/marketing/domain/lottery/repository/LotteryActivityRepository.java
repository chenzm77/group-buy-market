package com.github.chenzm77.marketing.domain.lottery.repository;

import com.github.chenzm77.marketing.domain.lottery.model.aggregate.LotteryActivity;

public interface LotteryActivityRepository {

    LotteryActivity findById(Long activityId);

    void save(LotteryActivity activity);

    LotteryActivity findForDraw(Long activityId);
    LotteryActivity findCurrentOrNext(long now);
    void markHomepageChanged();
    boolean overlapsPublished(long start, long end);
    Long pendingHomepageRevision();
    void acknowledgeInvalidation(long revision);
}
