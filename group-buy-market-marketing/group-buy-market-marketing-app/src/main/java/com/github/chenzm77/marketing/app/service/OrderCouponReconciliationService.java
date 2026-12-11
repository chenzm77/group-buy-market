package com.github.chenzm77.marketing.app.service;

import com.github.chenzm77.marketing.app.acl.OrderCreationDecisionProvider;
import com.github.chenzm77.marketing.domain.ordercoupon.model.aggregate.OrderCoupon;
import com.github.chenzm77.marketing.domain.ordercoupon.repository.OrderCouponRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;
import java.time.Instant;
import java.util.List;

/** 订单券对账：扫描长期 RESERVED，按 Order 创建决策 Confirm/Cancel；Order 不可用时保留。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderCouponReconciliationService {

    private static final int BATCH_SIZE = 100;
    private static final long RESERVED_AGE_SECONDS = 60;

    private final OrderCouponRepository orderCouponRepository;

    private final OrderCreationDecisionProvider orderCreationDecisionProvider;

    private final OrderCouponApplicationService orderCouponApplicationService;

    // 每轮固定截止时间。页中仍处于 TRYING 的订单在下一轮重访，避免挡住后面的分支。
    private Long afterCreatedAt;
    private Long afterOrderId;
    private long cutoff;

    public synchronized void reconcile() {
        if (afterOrderId == null) {
            cutoff = Instant.now().getEpochSecond() - RESERVED_AGE_SECONDS;
        }
        List<OrderCoupon> page = orderCouponRepository.findReservedBefore(cutoff, afterCreatedAt, afterOrderId, BATCH_SIZE);
        for (OrderCoupon branch : page) {
            try {
                reconcileOne(branch);
            } catch (Exception error) {
                log.warn("订单券对账失败 orderId={}", branch.getOrderId(), error);
            }
        }
        if (page.size() < BATCH_SIZE) {
            afterCreatedAt = null;
            afterOrderId = null;
        } else {
            OrderCoupon last = page.getLast();
            afterCreatedAt = last.getCreateTime();
            afterOrderId = last.getOrderId();
        }
    }

    private void reconcileOne(OrderCoupon branch) {
        Long orderId = branch.getOrderId();
        var decision = orderCreationDecisionProvider.query(orderId);
        if (!decision.isFound()) {
            log.warn("Order decision not found, keep reserved orderId={} (no blind release)", orderId);
            return;
        }
        if (decision.isCommitted()) {
            orderCouponApplicationService.confirmOrderCreation(orderId);
        } else if (decision.isAborted()) {
            orderCouponApplicationService.cancelOrderCreation(orderId);
        }
        // TRYING：保留
    }
}
