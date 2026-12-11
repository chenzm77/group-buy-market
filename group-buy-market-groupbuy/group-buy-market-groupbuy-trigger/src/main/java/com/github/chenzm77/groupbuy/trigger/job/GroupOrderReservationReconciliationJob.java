package com.github.chenzm77.groupbuy.trigger.job;

import com.github.chenzm77.groupbuy.app.service.GroupReservationReconciliationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

@Slf4j
@Component
public class GroupOrderReservationReconciliationJob {

    @Resource
    private GroupReservationReconciliationService reconciliation;

    @Scheduled(fixedDelay = 30_000)
    public void reconcile() {
        try {
            reconciliation.reconcile();
        } catch (Exception e) {
            log.error("GroupOrderReservationReconciliationJob failed", e);
        }
    }
}
