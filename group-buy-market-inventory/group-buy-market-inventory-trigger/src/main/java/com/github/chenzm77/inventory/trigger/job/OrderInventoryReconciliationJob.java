package com.github.chenzm77.inventory.trigger.job;

import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.app.service.ReservationScanCursor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import java.time.Instant;

/**
 * 订单库存对账定时任务：只委托 Application Service。
 * 扫描长期 RESERVED、查 Order 创建决策、分派 Confirm/Cancel 全部在 Application 层编排；
 * 具体资源 Confirm/Cancel 由 Domain Service 执行。Job 只持有调度常量与触发节奏。
 */
@Slf4j
@Component
public class OrderInventoryReconciliationJob {

    private static final int BATCH_SIZE = 100;
    /** 超过该秒数仍未推进才进入对账 */
    private static final long RESERVED_AGE_SECONDS = 60;

    // 固定本轮截止时间，让扫描能走到末尾，再从头复查仍未决的订单。
    private long scanBefore;
    private ReservationScanCursor after;

    @Resource
    private InventoryApplicationService inventoryApplicationService;

    @Scheduled(fixedDelay = 30_000)
    public void reconcile() {
        try {
            if (after == null) {
                scanBefore = Instant.now().getEpochSecond() - RESERVED_AGE_SECONDS;
            }
            after = inventoryApplicationService.reconcileReservedOrders(scanBefore, after, BATCH_SIZE);
        } catch (Exception e) {
            log.error("OrderInventoryReconciliationJob failed", e);
        }
    }
}
