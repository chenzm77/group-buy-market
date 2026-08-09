package com.github.chenzm77.order.trigger.job;

import com.github.chenzm77.order.app.service.OrderCreateSagaApplicationService;
import com.github.chenzm77.order.domain.service.saga.model.aggregate.OrderCreateSaga;
import com.github.chenzm77.order.domain.service.saga.repository.OrderCreateSagaRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.List;

/** COMPENSATING Saga 扫描重试：补偿失败后由本任务继续逆序补偿 */
@Slf4j
@Component
public class SagaCompensateScanJob {

    @Resource
    private OrderCreateSagaRepository sagaRepository;

    @Resource
    private OrderCreateSagaApplicationService sagaApplicationService;

    @Scheduled(fixedDelay = 60_000)
    public void retryCompensatingSagas() {
        try {
            List<OrderCreateSaga> sagas = sagaRepository.findCompensating();
            for (OrderCreateSaga saga : sagas) {
                if (saga.getRequestId() != null) {
                    sagaApplicationService.retryCompensate(saga.getRequestId());
                }
            }
        } catch (Exception e) {
            log.error("SagaCompensateScanJob retry compensating failed", e);
        }
    }
}
