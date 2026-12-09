package com.github.chenzm77.marketing.app.service;

import com.github.chenzm77.marketing.app.port.HomepageWheelCache;
import com.github.chenzm77.marketing.domain.lottery.repository.LotteryActivityRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class HomepageWheelInvalidation {

    private final LotteryActivityRepository activities;
    private final HomepageWheelCache cache;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void flush() {
        Long revision = activities.pendingHomepageRevision();
        if (revision == null)
            return;
        try {
            cache.invalidate();
        } catch (RuntimeException unavailable) {
            log.warn("首页转盘缓存失效等待重试 revision={}", revision, unavailable);
            return;
        }
        activities.acknowledgeInvalidation(revision);
    }
}
