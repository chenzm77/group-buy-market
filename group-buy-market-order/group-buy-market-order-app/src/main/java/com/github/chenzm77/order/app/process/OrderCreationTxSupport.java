package com.github.chenzm77.order.app.process;

import com.github.chenzm77.order.app.integration.outbound.command.CancelUnpaidOrderCommand;
import com.github.chenzm77.order.app.integration.outbound.event.OrderCreationAbortedEvent;
import com.github.chenzm77.order.app.integration.outbound.event.OrderCreationCommittedEvent;
import com.github.chenzm77.order.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.order.app.port.OrderCreationProcessRepository;
import com.github.chenzm77.order.app.port.OrderIdGenerator;
import com.github.chenzm77.order.app.process.model.NormalizedOrderRequest;
import com.github.chenzm77.order.app.process.model.OrderCreationProcessState;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.order.model.entity.OrderItem;
import com.github.chenzm77.order.domain.order.repository.OrderItemRepository;
import com.github.chenzm77.order.domain.order.repository.OrderRepository;
import com.github.chenzm77.order.domain.order.model.valueobject.PriceQuote;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import com.alibaba.fastjson.JSON;
import com.github.chenzm77.order.domain.order.model.valueobject.ShippingAddress;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;
import java.time.Instant;
import java.util.List;

/**
 * 创建流程本地短事务：禁止 RPC。
 * - getOrCreate：同事务分配 orderId + 冻结快照 + TRYING（REQUIRES_NEW）
 * - commitOrder：Order+items+Process CAS COMMITTED+两条 Outbox 同事务（REQUIRES_NEW）
 * - abortByOwner：Process CAS ABORTED+Aborted Outbox 同事务（REQUIRES_NEW）
 */
@Component
public class OrderCreationTxSupport {

    @Resource
    private OrderCreationProcessRepository processRepository;

    @Resource
    private OrderIdGenerator orderIdGenerator;

    @Resource
    private OrderRepository orderRepository;

    @Resource
    private OrderItemRepository orderItemRepository;

    @Resource
    private IntegrationMessagePublisher messagePublisher;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public OrderCreationProcessState getOrCreate(NormalizedOrderRequest req, String fingerprint, PriceQuote quote,
                                                 ShippingAddress shippingAddress,
                                                 String ownerToken, long leaseUntil, long decisionDeadline) {
        long now = Instant.now().getEpochSecond();
        Long orderId = orderIdGenerator.allocate(req.getRequestId());
        OrderCreationProcessState candidate = OrderCreationProcessState.builder()
                .requestId(req.getRequestId()).orderId(orderId).userId(req.getUserId()).orderType(req.getOrderType())
                .userCouponId(req.getUserCouponId()).groupAction(req.getGroupAction()).targetTeamId(req.getTeamId())
                .requestFingerprint(fingerprint)
                .requestSnapshotJson(JSON.toJSONString(req))
                .priceSnapshotJson(JSON.toJSONString(quote))
                .addressSnapshotJson(JSON.toJSONString(shippingAddress))
                .payableAmount(quote.getPayableAmount())
                .quoteExpireAt(decisionDeadline * 1000L)
                .status(OrderCreationProcessState.TRYING)
                .ownerToken(ownerToken).leaseUntil(leaseUntil).decisionDeadline(decisionDeadline)
                .lastProgressAt(now).retryCount(0).version(0L).createTime(now).updateTime(now)
                .build();
        if (processRepository.saveIfAbsent(candidate)) {
            return candidate;
        }
        // 仅在唯一键冲突时读取并发胜出的流程。
        OrderCreationProcessState loaded = processRepository.findByRequestId(req.getRequestId());
        if (loaded == null) {
            throw new AppException(
                    ResponseCode.SYSTEM_ERROR.getCode(),
                    "创建流程建立失败",
                    ResponseCode.SYSTEM_ERROR.getCategory());
        }
        return loaded;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void commitOrder(Long orderId, String ownerToken, Order order,
                            List<OrderItem> items, Long teamId, Long teamMemberId, long now) {
        order.setId(orderId);
        orderRepository.save(order);
        if (items != null && !items.isEmpty()) {
            items.forEach(item -> item.setOrderId(orderId));
            orderItemRepository.saveAll(items);
        }
        int cas = processRepository.casToCommitted(orderId, ownerToken, Instant.now().getEpochSecond());
        if (cas != 1) {
            // 租约已失效/owner 变更：订单与 items 必须回滚
            throw new AppException(
                    ResponseCode.ORDER_CREATION_LEASE_LOST.getCode(),
                    "创建流程租约失效，提交失败 orderId=" + orderId,
                    ResponseCode.ORDER_CREATION_LEASE_LOST.getCategory());
        }
        // 同事务 Outbox：Committed + 延时关单
        long deadlineAt = order.getPaymentDeadlineAt();
        long deliverAtSec = deadlineAt / 1000;
        messagePublisher.publish(Constants.MqTopic.ORDER_EVENT, Constants.MqTag.ORDER_CREATION_COMMITTED,
                OrderCreationCommittedEvent.builder()
                        .orderId(orderId).orderType(order.getOrderType())
                        .userCouponId(order.getUserCouponId()).activityId(order.getActivityId())
                        .occurredAt(now * 1000L)
                        .build(),
                String.valueOf(orderId), "OrderCreationCommitted:" + orderId, null);
        messagePublisher.publishDelay(Constants.MqTopic.ORDER_COMMAND, Constants.MqTag.CANCEL_UNPAID_ORDER,
                CancelUnpaidOrderCommand.builder()
                        .orderId(orderId).expectedStatus(Constants.OrderStatus.CREATED)
                        .deadlineAt(deadlineAt)
                        .build(),
                String.valueOf(orderId),
                "CancelUnpaidOrder:" + orderId + ":" + deadlineAt,
                null, deliverAtSec);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void abortByOwner(Long orderId, String ownerToken, String code, String reason, String orderType,
                             Long userCouponId, Long activityId, long now) {
        int cas = processRepository.casToAbortedByOwner(orderId, ownerToken, code, reason, now);
        if (cas != 1) {
            OrderCreationProcessState p = processRepository.findByOrderId(orderId);
            if (p != null && p.isCommitted()) {
                return; // 已提交，不再 abort
            }
            throw new AppException(
                    ResponseCode.ORDER_CREATION_PROCESSING.getCode(),
                    "创建流程已被他人推进，无法终止 orderId=" + orderId,
                    ResponseCode.ORDER_CREATION_PROCESSING.getCategory());
        }
        messagePublisher.publish(Constants.MqTopic.ORDER_EVENT, Constants.MqTag.ORDER_CREATION_ABORTED,
                OrderCreationAbortedEvent.builder()
                        .orderId(orderId).orderType(orderType)
                        .userCouponId(userCouponId).activityId(activityId)
                        .reasonCode(code).occurredAt(now * 1000L)
                        .build(),
                String.valueOf(orderId), "OrderCreationAborted:" + orderId, null);
    }

    /**
     * 恢复任务使用的独立短事务：创建决定与 Aborted Outbox 必须原子提交。
     * Job 只负责扫描，不能依赖同类自调用上的 @Transactional。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean abortByRecovery(OrderCreationProcessState process, long now) {
        int cas = processRepository.casToAbortedByRecovery(process.getOrderId(),
                "ORDER_CREATION_TIMEOUT", "decision deadline exceeded", now);
        if (cas != 1) {
            return false;
        }
        Long activityId = null;
        if (process.getRequestSnapshotJson() != null) {
            activityId = JSON.parseObject(process.getRequestSnapshotJson()).getLong("activityId");
        }
        messagePublisher.publish(Constants.MqTopic.ORDER_EVENT, Constants.MqTag.ORDER_CREATION_ABORTED,
                OrderCreationAbortedEvent.builder()
                        .orderId(process.getOrderId()).orderType(process.getOrderType())
                        .userCouponId(process.getUserCouponId()).activityId(activityId)
                        .reasonCode("ORDER_CREATION_TIMEOUT")
                        .occurredAt(now * 1000L)
                        .build(),
                String.valueOf(process.getOrderId()),
                "OrderCreationAborted:" + process.getOrderId(),
                null);
        return true;
    }
}
