package com.github.chenzm77.refund.trigger.job;

import com.github.chenzm77.refund.domain.refund.repository.RefundOrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

@Slf4j
@Component
@RequiredArgsConstructor
public class RefundProgressMonitor {
    private final RefundOrderRepository refunds;

    @Scheduled(fixedDelayString = "${refund.progress-monitor.interval-ms:300000}")
    public void reportStalledRefunds() {
        long threshold = Instant.now().minus(Duration.ofMinutes(30)).getEpochSecond();
        long stalled = refunds.countStalledProcessing(threshold);
        if (stalled > 0) {
            log.warn("event=refund.processing.stalled count={} thresholdSeconds=1800", stalled);
        }
    }
}
