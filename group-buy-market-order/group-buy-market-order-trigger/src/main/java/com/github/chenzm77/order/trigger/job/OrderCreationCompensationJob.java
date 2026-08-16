package com.github.chenzm77.order.trigger.job;

import com.github.chenzm77.order.app.process.OrderCreationProcess;
import com.github.chenzm77.order.app.process.model.OrderCreationSaga;
import com.github.chenzm77.order.app.port.OrderCreationSagaRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.List;

/** Retries only Sagas that have durably entered COMPENSATING. */
@Slf4j
@Component
public class OrderCreationCompensationJob {
    @Resource
    private OrderCreationSagaRepository sagaRepository;
    @Resource
    private OrderCreationProcess orderCreationProcess;

    @Scheduled(fixedDelay = 60_000)
    public void retryUnfinishedCompensations() {
        List<OrderCreationSaga> sagas;
        try {
            sagas = sagaRepository.findCompensating();
        } catch (Exception error) {
            log.error("Failed to scan unfinished order-creation compensations", error);
            return;
        }

        for (OrderCreationSaga saga : sagas) {
            if (saga.getRequestId() == null) {
                continue;
            }
            try {
                orderCreationProcess.retryCompensation(saga.getRequestId());
            } catch (Exception error) {
                // One broken process must not prevent the remaining rows in this
                // scan batch from being retried.
                log.error("Failed to retry order-creation compensation, requestId={}",
                        saga.getRequestId(), error);
            }
        }
    }
}