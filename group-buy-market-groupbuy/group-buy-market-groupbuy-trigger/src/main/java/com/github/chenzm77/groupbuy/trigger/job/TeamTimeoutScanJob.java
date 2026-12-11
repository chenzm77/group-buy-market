package com.github.chenzm77.groupbuy.trigger.job;

import com.github.chenzm77.groupbuy.app.service.GroupReservationReconciliationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

@Slf4j
@Component
public class TeamTimeoutScanJob {

    @Resource
    private GroupReservationReconciliationService reconciliation;

    @Scheduled(fixedDelay = 60_000)
    public void scanExpiredTeams() {
        try {
            reconciliation.scanExpiredTeams();
        } catch (Exception e) {
            log.error("TeamTimeoutScanJob scan expired teams failed", e);
        }
    }
}
