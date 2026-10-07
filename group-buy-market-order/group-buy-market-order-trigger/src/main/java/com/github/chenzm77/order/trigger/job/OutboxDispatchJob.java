package com.github.chenzm77.order.trigger.job;

import com.github.chenzm77.order.infrastructure.adapter.outbox.OutboxDispatcher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

/**
 * Outbox 后台扫描任务：每 5 秒补发一批仍为 PENDING 的消息。
 * 事务提交后的立即发送与这里复用同一个 OutboxDispatcher；进程崩溃后也由本任务补发。
 */
@Slf4j
@Component
public class OutboxDispatchJob {

    private static final int BATCH_SIZE = 100;

    @Resource
    private OutboxDispatcher outboxDispatcher;

    @Scheduled(fixedDelay = 5000)
    public void dispatchPending() {
        try {
            int count = outboxDispatcher.dispatchDue(BATCH_SIZE);
            if (count > 0) {
                log.info("outbox dispatch scan processed {} messages", count);
            }
        } catch (Exception e) {
            log.error("outbox dispatch scan failed", e);
        }
    }
}
