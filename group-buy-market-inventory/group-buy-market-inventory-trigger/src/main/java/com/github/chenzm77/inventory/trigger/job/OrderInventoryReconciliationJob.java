package com.github.chenzm77.inventory.trigger.job;

import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.domain.acl.OrderCreationDecisionProvider;
import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;
import com.github.chenzm77.inventory.domain.orderinventory.repository.OrderInventoryRepository;
import com.github.chenzm77.inventory.types.common.Constants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.time.Instant;
import java.util.List;

/**
 * 订单库存对账：扫描长期 RESERVED，按 Order 创建决策 Confirm/Cancel。
 * 不按本地年龄盲目释放：Order 不可用/找不到/TRYING 时保留。
 */
@Slf4j
@Component
public class OrderInventoryReconciliationJob {

    private static final int BATCH_SIZE = 100;
    /** 超过该秒数仍未推进才进入对账 */
    private static final long RESERVED_AGE_SECONDS = 60;

    @Resource
    private OrderInventoryRepository orderInventoryRepository;

    @Resource
    private OrderCreationDecisionProvider orderCreationDecisionProvider;

    @Resource
    private InventoryApplicationService inventoryApplicationService;

    @Scheduled(fixedDelay = 30_000)
    public void reconcile() {
        try {
            long before = Instant.now().getEpochSecond() - RESERVED_AGE_SECONDS;
            List<OrderInventory> reserved = orderInventoryRepository.findReservedForReconcile(before, BATCH_SIZE);
            for (OrderInventory oi : reserved) {
                reconcileOne(oi);
            }
        } catch (Exception e) {
            log.error("OrderInventoryReconciliationJob failed", e);
        }
    }

    private void reconcileOne(OrderInventory oi) {
        Long orderId = oi.getOrderId();
        OrderCreationDecisionProvider.OrderCreationDecision decision;
        try {
            decision = orderCreationDecisionProvider.query(orderId);
        } catch (Exception e) {
            log.warn("Order decision query failed, keep reserved orderId={}", orderId, e);
            return; // RPC 失败：保留，下次再查
        }
        if (!decision.isFound()) {
            log.warn("Order decision not found, keep reserved orderId={} (no blind release)", orderId);
            return;
        }
        if (decision.isCommitted()) {
            inventoryApplicationService.confirmOrderCreation(orderId);
        } else if (decision.isAborted()) {
            inventoryApplicationService.cancelOrderCreation(orderId);
        } else {
            // TRYING：保留
        }
    }
}
