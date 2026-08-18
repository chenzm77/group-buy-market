package com.github.chenzm77.groupbuy.trigger.job;

import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import com.github.chenzm77.groupbuy.domain.acl.OrderCreationDecisionProvider;
import com.github.chenzm77.groupbuy.domain.reservation.model.aggregate.GroupOrderReservation;
import com.github.chenzm77.groupbuy.domain.reservation.repository.GroupOrderReservationRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.time.Instant;
import java.util.List;

/** 拼团预留对账：扫描长期 TRIED，按 Order 创建决策 Confirm/Cancel；Order 不可用/TRYING 时保留。 */
@Slf4j
@Component
public class GroupOrderReservationReconciliationJob {

    private static final int BATCH_SIZE = 100;
    private static final long TRIED_AGE_SECONDS = 60;

    @Resource
    private GroupOrderReservationRepository reservationRepository;

    @Resource
    private OrderCreationDecisionProvider orderCreationDecisionProvider;

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Scheduled(fixedDelay = 30_000)
    public void reconcile() {
        try {
            long before = Instant.now().getEpochSecond() - TRIED_AGE_SECONDS;
            List<GroupOrderReservation> tried = reservationRepository.findTriedBefore(before, BATCH_SIZE);
            for (GroupOrderReservation r : tried) {
                reconcileOne(r);
            }
        } catch (Exception e) {
            log.error("GroupOrderReservationReconciliationJob failed", e);
        }
    }

    private void reconcileOne(GroupOrderReservation r) {
        Long orderId = r.getOrderId();
        OrderCreationDecisionProvider.OrderCreationDecision decision;
        try {
            decision = orderCreationDecisionProvider.query(orderId);
        } catch (Exception e) {
            log.warn("Order decision query failed, keep tried orderId={}", orderId, e);
            return;
        }
        if (!decision.isFound()) {
            log.warn("Order decision not found, keep tried orderId={} (no blind release)", orderId);
            return;
        }
        if (decision.isCommitted()) {
            groupBuyApplicationService.confirmOrderCreation(orderId);
        } else if (decision.isAborted()) {
            groupBuyApplicationService.cancelOrderCreation(orderId);
        }
        // TRYING：保留
    }
}
