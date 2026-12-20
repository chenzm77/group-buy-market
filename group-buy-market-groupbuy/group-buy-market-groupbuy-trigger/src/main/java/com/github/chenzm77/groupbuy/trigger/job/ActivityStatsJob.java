package com.github.chenzm77.groupbuy.trigger.job;

import com.github.chenzm77.groupbuy.app.port.ActivityStatsRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 展示统计允许短暂滞后。每批独立提交，限制单轮工作量，给其他定时任务留出执行时间。 */
@Component
@RequiredArgsConstructor
public class ActivityStatsJob {
    private static final int BATCH_SIZE = 256;
    private final ActivityStatsRepository stats;

    @Scheduled(fixedDelayString = "${groupbuy.stats.flush-delay-ms:1000}")
    public void flush() {
        for (int batch = 0; batch < 8; batch++) {
            if (stats.flushPending(BATCH_SIZE) < BATCH_SIZE) return;
        }
    }
}
