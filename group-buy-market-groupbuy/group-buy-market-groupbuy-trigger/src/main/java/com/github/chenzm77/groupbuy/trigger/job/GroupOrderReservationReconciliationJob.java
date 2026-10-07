package com.github.chenzm77.groupbuy.trigger.job;

import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import java.time.Instant;

/**
 * 拼团预留对账定时任务：只委托 Application Service。
 * 扫描长期 TRIED、查 Order 创建决策、分派 Confirm/Cancel 全部在 Application 层编排；
 * 具体资源 Confirm/Cancel 由 Domain Service 执行。Job 只持有调度常量与触发节奏。
 */
@Slf4j
@Component
public class GroupOrderReservationReconciliationJob {

    private static final int BATCH_SIZE = 100;
    private static final long TRIED_AGE_SECONDS = 60;

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Scheduled(fixedDelay = 30_000)
    public void reconcile() {
        try {
            long before = Instant.now().getEpochSecond() - TRIED_AGE_SECONDS;
            groupBuyApplicationService.reconcileTriedReservations(before, BATCH_SIZE);
        } catch (Exception e) {
            log.error("GroupOrderReservationReconciliationJob failed", e);
        }
    }
}
