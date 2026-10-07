package com.github.chenzm77.order.trigger.job;

import com.github.chenzm77.order.app.port.OrderCreationProcessRepository;
import com.github.chenzm77.order.app.process.OrderCreationTxSupport;
import com.github.chenzm77.order.app.process.model.OrderCreationProcessState;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import java.time.Instant;
import java.util.List;

/**
 * 创建流程恢复任务：扫描 TRYING 且租约过期、决定期限已到、长期无推进的流程，
 * 逐条独立短事务 TRYING->ABORTED CAS + OrderCreationAborted Outbox。
 * 不得同步 Cancel RPC、不得处理有效租约。
 */
@Slf4j
@Component
public class OrderCreationRecoveryJob {

    private static final int BATCH_SIZE = 100;
    /** last_progress_at 距今超过该秒数才处理 */
    private static final long SILENT_SECONDS = 60;

    @Resource
    private OrderCreationProcessRepository processRepository;

    @Resource
    private OrderCreationTxSupport txSupport;

    @Scheduled(fixedDelay = 30_000)
    public void recover() {
        try {
            long now = Instant.now().getEpochSecond();
            List<OrderCreationProcessState> recoverable = processRepository.findRecoverable(now, BATCH_SIZE);
            for (OrderCreationProcessState p : recoverable) {
                if (p.getLastProgressAt() != null && now - p.getLastProgressAt() < SILENT_SECONDS) {
                    continue;
                }
                if (txSupport.abortByRecovery(p, now)) {
                    log.info("order creation recovered ABORTED orderId={} requestId={}",
                            p.getOrderId(), p.getRequestId());
                }
            }
        } catch (Exception e) {
            log.error("OrderCreationRecoveryJob failed", e);
        }
    }
}
