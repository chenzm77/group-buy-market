package com.github.chenzm77.marketing.trigger.job;

import com.github.chenzm77.marketing.app.service.HomepageWheelInvalidation;
import com.github.chenzm77.marketing.app.service.LotteryApplicationService.HomepageChanged;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class HomepageWheelInvalidationJob {
    private final HomepageWheelInvalidation invalidation;

    @TransactionalEventListener
    public void afterCommit(HomepageChanged event) {
        invalidation.flush();
    }

    @Scheduled(fixedDelay = 5000)
    public void retry() {
        invalidation.flush();
    }
}
