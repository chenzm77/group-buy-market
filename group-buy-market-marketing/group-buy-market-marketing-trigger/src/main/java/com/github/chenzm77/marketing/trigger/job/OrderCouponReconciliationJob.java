package com.github.chenzm77.marketing.trigger.job;

import com.github.chenzm77.marketing.app.service.OrderCouponReconciliationService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class OrderCouponReconciliationJob {
    private final OrderCouponReconciliationService reconciliation;

    @Scheduled(fixedDelay = 30_000)
    public void reconcile() {
        reconciliation.reconcile();
    }
}
