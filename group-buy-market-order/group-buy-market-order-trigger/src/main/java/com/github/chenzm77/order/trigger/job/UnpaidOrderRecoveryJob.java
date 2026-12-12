package com.github.chenzm77.order.trigger.job;

import com.github.chenzm77.order.app.service.OrderApplicationService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class UnpaidOrderRecoveryJob {
    private final OrderApplicationService orders;
    private long afterOrderId;

    @Scheduled(fixedDelayString = "${order.unpaid.scan-delay-ms:15000}")
    public void recover() {
        afterOrderId = orders.scanExpiredUnpaid(afterOrderId, 100);
    }
}
