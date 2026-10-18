package com.github.chenzm77.payment.trigger.job;

import com.github.chenzm77.payment.infrastructure.adapter.outbox.OutboxDispatcher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

@Slf4j
@Component
public class OutboxDispatchJob {
    @Resource
    private OutboxDispatcher dispatcher;

    @Scheduled(fixedDelay = 5000)
    public void dispatchPending() {
        try {
            dispatcher.dispatchDue(100);
        } catch (Exception e) {
            log.error("payment outbox scan failed", e);
        }
    }
}
