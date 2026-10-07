package com.github.chenzm77.marketing.trigger.job;

import com.github.chenzm77.marketing.app.service.MarketingApplicationService;
import com.github.chenzm77.marketing.domain.acl.OrderCreationDecisionProvider;
import com.github.chenzm77.marketing.domain.ordercoupon.model.aggregate.OrderCoupon;
import com.github.chenzm77.marketing.domain.ordercoupon.repository.OrderCouponRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import java.time.Instant;
import java.util.List;

/** 订单券对账：扫描长期 RESERVED，按 Order 创建决策 Confirm/Cancel；Order 不可用时保留。 */
@Slf4j
@Component
public class OrderCouponReconciliationJob {

    private static final int BATCH_SIZE = 100;
    private static final long RESERVED_AGE_SECONDS = 60;

    @Resource
    private OrderCouponRepository orderCouponRepository;

    @Resource
    private OrderCreationDecisionProvider orderCreationDecisionProvider;

    @Resource
    private MarketingApplicationService marketingApplicationService;

    @Scheduled(fixedDelay = 30_000)
    public void reconcile() {
        try {
            long before = Instant.now().getEpochSecond() - RESERVED_AGE_SECONDS;
            List<OrderCoupon> reserved = orderCouponRepository.findReservedBefore(before, BATCH_SIZE);
            for (OrderCoupon oc : reserved) {
                reconcileOne(oc);
            }
        } catch (Exception e) {
            log.error("OrderCouponReconciliationJob failed", e);
        }
    }

    private void reconcileOne(OrderCoupon oc) {
        Long orderId = oc.getOrderId();
        OrderCreationDecisionProvider.OrderCreationDecision decision;
        try {
            decision = orderCreationDecisionProvider.query(orderId);
        } catch (Exception e) {
            log.warn("Order decision query failed, keep reserved orderId={}", orderId, e);
            return;
        }
        if (!decision.isFound()) {
            log.warn("Order decision not found, keep reserved orderId={} (no blind release)", orderId);
            return;
        }
        if (decision.isCommitted()) {
            marketingApplicationService.confirmOrderCreation(orderId);
        } else if (decision.isAborted()) {
            marketingApplicationService.cancelOrderCreation(orderId);
        }
        // TRYING：保留
    }
}
