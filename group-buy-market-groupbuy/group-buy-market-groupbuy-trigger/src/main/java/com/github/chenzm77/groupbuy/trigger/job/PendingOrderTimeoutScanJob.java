package com.github.chenzm77.groupbuy.trigger.job;

import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * PENDING_ORDER 幽灵占位短超时扫描：占位但订单未创建的超时清理并释放团位。
 * 与 TeamTimeoutScanJob（FORMING 团到期）是两个不同任务。
 */
@Slf4j
@Component
public class PendingOrderTimeoutScanJob {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Scheduled(fixedDelay = 60_000)
    public void scanPendingOrders() {
        try {
            groupBuyApplicationService.scanExpiredPendingOrders();
        } catch (Exception e) {
            log.error("PendingOrderTimeoutScanJob scan pending orders failed", e);
        }
    }
}
