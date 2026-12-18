package com.github.chenzm77.order.app.service;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.order.api.dto.*;
import com.github.chenzm77.order.app.integration.inbound.event.RefundStatusChangedEventMessage;
import com.github.chenzm77.order.domain.order.repository.OrderRepository;
import com.github.chenzm77.order.app.acl.PaymentDecisionProvider;
import com.github.chenzm77.order.app.acl.PaymentDecisionProvider.Decision;
import com.github.chenzm77.order.app.integration.inbound.command.CancelUnpaidOrderCommandMessage;
import com.github.chenzm77.order.app.integration.inbound.event.FulfillmentArrivedEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.FulfillmentShippedEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.PaymentRefundedEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.PaymentRefundFailedEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.PaymentSucceededEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.TeamClosedEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.TeamSucceededEventMessage;
import com.github.chenzm77.order.app.integration.outbound.command.CancelGroupMemberCommand;
import com.github.chenzm77.order.app.integration.outbound.command.ClosePaymentCommand;
import com.github.chenzm77.order.app.integration.outbound.command.MarkOrderInventorySoldCommand;
import com.github.chenzm77.order.app.integration.outbound.command.CreateFulfillmentCommand;
import com.github.chenzm77.order.app.integration.outbound.command.RefundPaymentCommand;
import com.github.chenzm77.order.app.integration.outbound.command.MarkGroupMemberPaidCommand;
import com.github.chenzm77.order.app.integration.outbound.command.RefundGroupMemberCommand;
import com.github.chenzm77.order.app.integration.outbound.command.ReverseOrderInventoryCommand;
import com.github.chenzm77.order.app.integration.outbound.command.ReleaseCouponCommand;
import com.github.chenzm77.order.app.integration.outbound.command.ReleaseOrderInventoryCommand;
import com.github.chenzm77.order.app.integration.outbound.command.RestoreCouponCommand;
import com.github.chenzm77.order.app.integration.outbound.command.UseCouponCommand;
import com.github.chenzm77.order.app.integration.outbound.event.OrderReadyToShipEvent;
import com.github.chenzm77.order.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.order.app.port.OrderCreationProcessRepository;
import com.github.chenzm77.order.app.process.OrderCreationTccProcess;
import com.github.chenzm77.order.app.process.model.OrderCreationProcessState;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.order.model.entity.OrderItem;
import com.github.chenzm77.order.domain.order.model.valueobject.OrderStateTransition;
import com.github.chenzm77.order.domain.order.service.OrderDomainService;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.enums.ResponseCode;
import jakarta.annotation.Resource;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
public class OrderApplicationService {
    private static final long PAYMENT_REVIEW_GRACE_MS = 120_000;

    @Resource
    private PaymentDecisionProvider paymentDecisions;

    @Resource
    private OrderDomainService orderDomainService;

    @Resource
    private PlatformTransactionManager transactionManager;

    @Resource
    private IntegrationMessagePublisher messagePublisher;

    @Resource
    private OrderRepository orders;

    @Resource
    private OrderCreationProcessRepository processRepository;

    @Resource
    private OrderCreationTccProcess orderCreationTccProcess;

    /** 每个受影响订单独立提交，Order 用自己的支付状态决定释放或退款。 */
    public void handleTeamClosed(TeamClosedEventMessage message) {
        if (message.getTeamId() == null || message.getOrderIds() == null) {
            throw new IllegalArgumentException("TeamClosed 缺少 teamId 或 orderIds");
        }
        TransactionTemplate transactions = new TransactionTemplate(transactionManager);
        List<RuntimeException> failures = new ArrayList<>();
        for (Long orderId : message.getOrderIds().stream().filter(Objects::nonNull).distinct().toList()) {
            try {
                transactions.executeWithoutResult(ignored -> {
                    Order order = orderDomainService.getOrderForUpdate(orderId);
                    if (!order.isGroupBuy() || !Objects.equals(order.getTeamId(), message.getTeamId())) {
                        throw new IllegalArgumentException("关团事件与订单所属团不匹配 orderId=" + orderId);
                    }
                    OrderStateTransition transition = orderDomainService.handleTeamTimeout(order);
                    if (transition.isChanged()) {
                        Order closed = transition.getOrder();
                        if (Constants.OrderStatus.CLOSED.equals(closed.getStatus())) {
                            startSystemRefund(closed, "TEAM_TIMEOUT_REFUND");
                            publishInventoryAndCouponRestoration(closed, closed.getSystemRefundNo(), true);
                        } else {
                            releaseUnpaidOrderResources(closed, "TEAM_TIMEOUT");
                        }
                    }
                });
            } catch (RuntimeException failure) {
                failures.add(failure);
                log.warn("处理关团订单失败 teamId={} orderId={}", message.getTeamId(), orderId, failure);
            }
        }
        if (!failures.isEmpty()) throw new IllegalStateException("关团仍有未处理订单", failures.getFirst());
    }

    /** 整条消息不共用事务；每个订单独立提交，失败项在 MQ 重试时由业务幂等兜底。 */
    public void handleTeamSucceeded(TeamSucceededEventMessage m) {
        TransactionTemplate transactions = new TransactionTemplate(transactionManager);
        if (m.getTeamId() == null || m.getOrderIds() == null) {
            throw new IllegalArgumentException("TeamSucceeded 缺少 teamId 或 orderIds");
        }
        List<Long> orderIds = m.getOrderIds().stream()
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (orderIds.isEmpty()) {
            return;
        }
        List<RuntimeException> failures = new ArrayList<>();
        for (Long orderId : orderIds) {
            try {
                transactions.executeWithoutResult(status -> handleGroupSuccessForOrder(orderId, m.getTeamId()));
            } catch (RuntimeException e) {
                failures.add(e);
                log.error("TeamSucceeded item failed, teamId={}, orderId={}", m.getTeamId(), orderId, e);
            }
        }
        if (!failures.isEmpty()) {
            throw new RuntimeException("TeamSucceeded contains failed order items", failures.get(0));
        }
    }

    public CreateOrderResponseDTO createOrder(CreateOrderCommandDTO request, Long userId) {
        return orderCreationTccProcess.createOrder(request, userId);
    }

    public OrderDTO queryOrder(QueryOrderRequestDTO request, Long userId) {
        Long orderId = request.getOrderId();
        Order order = orderDomainService.getUserOrder(orderId, userId);
        return toOrderDTOWithItems(order);
    }

    public List<OrderDTO> listOrders(ListOrdersRequestDTO request, Long userId) {
        if (request == null) request = new ListOrdersRequestDTO();
        int limit = request.getLimit() == null ? 20 : request.getLimit();
        Long time = request.getBeforeCreateTime();
        Long id = request.getBeforeOrderId();
        String filter = request.getFilter() == null ? "ALL" : request.getFilter();
        if (userId == null || userId <= 0 || limit < 1 || limit > 100 || (time == null) != (id == null)
                || (time != null && (time <= 0 || id <= 0))
                || !List.of("ALL", "CREATED", "WAIT_GROUP", "WAIT_SHIP", "WAIT_RECEIVE", "RECEIVED",
                            "AFTER_SALES", "CLOSED", "CANCELLED").contains(filter)) {
            throw failure(ResponseCode.INVALID_PARAMETER);
        }
        return orders.findUserOrders(userId, filter, time, id, limit).stream().map(this::toOrderDTOWithItems).toList();
    }

    public RefundOrderSnapshotDTO queryRefundOrder(Long orderId, Long userId) {
        Order order = orderDomainService.getUserOrder(orderId, userId);
        Long amount = order.getPayableAmount() == null ? order.getAmount() : order.getPayableAmount();
        return new RefundOrderSnapshotDTO(order.getId(), order.getUserId(), amount, order.getStatus());
    }

    /** 创建决策只读查询（读取 Process，不改变租约；供三参与者对账） */
    public OrderCreationDecisionDTO queryOrderCreationDecision(Long orderId) {
        OrderCreationProcessState p = processRepository.findByOrderId(orderId);
        if (p == null) {
            return OrderCreationDecisionDTO.builder().found(false).orderId(orderId).build();
        }
        return OrderCreationDecisionDTO.builder()
                .found(true).orderId(orderId).status(p.getStatus())
                .leaseUntil(p.getLeaseUntil()).decisionDeadline(p.getDecisionDeadline())
                .updateTime(p.getUpdateTime()).build();
    }

    @Transactional
    public void cancelOrder(CancelOrderCommandDTO request, Long userId) {
        Long orderId = request.getOrderId();
        OrderStateTransition r = orderDomainService.cancelOrder(orderId, userId);
        if (!r.isChanged()) {
            return; // 已取消：幂等 no-op，不重复释放资源
        }
        releaseUnpaidOrderResources(r.getOrder(), "USER_CANCEL");
    }

    @Transactional
    public void handlePaymentSuccess(PaymentSucceededEventMessage message) {
        Order current = orderDomainService.getOrderForUpdate(message.getOrderId());
        applyPaymentSuccess(current, message.getPaidAt(), message.getPaidAmount());
    }

    private void applyPaymentSuccess(Order current, Long paidAt, Long paidAmount) {
        Long expectedAmount = current.getPayableAmount() == null ? current.getAmount() : current.getPayableAmount();
        if (!Objects.equals(expectedAmount, paidAmount) || paidAt == null || paidAt <= 0) {
            throw new IllegalArgumentException("支付金额或付款时间与订单不符 orderId=" + current.getId());
        }
        if (Constants.OrderStatus.CANCELLED.equals(current.getStatus())) {
            startSystemRefund(current, "PAYMENT_AFTER_ORDER_CLOSED");
            return;
        }
        if (Constants.OrderStatus.CREATED.equals(current.getStatus()) && current.getPaymentDeadlineAt() != null
                && paidAt != null && paidAt >= current.getPaymentDeadlineAt()) {
            handleTimeoutCancel(current);
            startSystemRefund(current, "PAYMENT_AFTER_DEADLINE");
            return;
        }
        OrderStateTransition r = orderDomainService.handlePaymentSuccess(current);
        if (!r.isChanged()) {
            return; // 已推进/重复支付：幂等 no-op，不重复写下游 Outbox
        }
        Order order = r.getOrder();
        if (order.isGroupBuy()) {
            publishMarkGroupMemberPaid(order, paidAt);
        } else {
            enterWaitShip(order);
        }
        publishUseCoupon(order);
    }

    private void handleGroupSuccessForOrder(Long orderId, Long teamId) {
        var transition = orderDomainService.handleGroupSuccessForOrder(orderId, teamId);
        if (transition.isChanged()) enterWaitShip(transition.getOrder());
    }

    private void handleTimeoutCancel(Order order) {
        if (!Constants.OrderStatus.CREATED.equals(order.getStatus())) return;
        OrderStateTransition transition = orderDomainService.handleTeamTimeout(order);
        if (transition.isChanged()) releaseUnpaidOrderResources(transition.getOrder(), "TIMEOUT_CANCEL");
    }

    private void releaseUnpaidOrderResources(Order order, String reason) {
        publishReleaseOrderInventory(order, reason);
        publishCancelGroupMember(order, reason);
        publishReleaseCoupon(order, reason);
        String key = order.getId().toString();
        messagePublisher.publish(Constants.MqTopic.PAYMENT_COMMAND, Constants.MqTag.CLOSE_PAYMENT,
                new ClosePaymentCommand(order.getId()), key, "ClosePayment:" + key, key);
    }

    /** 延时消息按档位投递。扫到期订单时复用同一决策，游标避免故障订单挡住后面的页。 */
    public long scanExpiredUnpaid(long afterOrderId, int limit) {
        var ids = orders.findExpiredUnpaid(System.currentTimeMillis(), afterOrderId, limit);
        for (Long orderId : ids) {
            try {
                checkExpiredOrder(orderId, Constants.OrderStatus.CREATED, null);
            } catch (RuntimeException failure) {
                log.warn("超时订单待下轮核对 orderId={}", orderId, failure);
            }
        }
        return ids.size() == limit ? ids.getLast() : 0L;
    }

    /** 先向渠道核对，再锁定订单作出最终决定。 */
    public void handleCancelUnpaidOrder(CancelUnpaidOrderCommandMessage message) {
        Long orderId = message.getOrderId();
        String expectedStatus = message.getExpectedStatus();
        Long deadlineAtMs = message.getDeadlineAt();
        if (deadlineAtMs != null && System.currentTimeMillis() < deadlineAtMs) {
            // 消息提前到达：抛异常交给 RocketMQ 重试，不能提前关单
            throw new AppException(
                    ResponseCode.ORDER_STATUS_INVALID.getCode(),
                    "未到截止时间，延时消息提前到达 orderId=" + orderId,
                    ResponseCode.ORDER_STATUS_INVALID.getCategory());
        }
        checkExpiredOrder(orderId, expectedStatus, deadlineAtMs);
    }

    private void checkExpiredOrder(Long orderId, String expectedStatus, Long deadlineAtMs) {
        Order snapshot = orderDomainService.getOrder(orderId);
        if (!awaitingPayment(snapshot, expectedStatus)) return;
        Long deadline = snapshot.getPaymentDeadlineAt() == null ? deadlineAtMs : snapshot.getPaymentDeadlineAt();
        if (deadline == null) throw new IllegalStateException("订单缺少支付截止时间 orderId=" + orderId);
        if (System.currentTimeMillis() < deadline) throw new IllegalStateException("订单尚未到支付截止时间");
        Decision decision = checkPayment(orderId, deadline);
        if (decision.status() == PaymentDecisionProvider.Status.UNKNOWN
                && System.currentTimeMillis() < deadline + PAYMENT_REVIEW_GRACE_MS) {
            throw new IllegalStateException("等待渠道确认付款结果 orderId=" + orderId);
        }

        new TransactionTemplate(transactionManager).executeWithoutResult(ignored -> {
            Order current = orderDomainService.getOrderForUpdate(orderId);
            if (decision.status() == PaymentDecisionProvider.Status.PAID) {
                applyPaymentSuccess(current, decision.paidAt(), decision.amount());
            } else if (awaitingPayment(current, expectedStatus)) {
                handleTimeoutCancel(current);
            }
        });
    }

    public GroupPaymentReviewDTO reconcileGroupMemberPayment(Long orderId, Long teamId) {
        Order snapshot = orderDomainService.getOrder(orderId);
        if (!snapshot.isGroupBuy() || !Objects.equals(snapshot.getTeamId(), teamId)) {
            throw new IllegalArgumentException("待核对订单与拼团不匹配 orderId=" + orderId);
        }
        if (!awaitingPayment(snapshot, null) && !Constants.OrderStatus.WAIT_GROUP.equals(snapshot.getStatus())) {
            return new GroupPaymentReviewDTO(GroupPaymentReviewDTO.Status.SETTLED, null);
        }
        if (snapshot.getPaymentDeadlineAt() == null) {
            return new GroupPaymentReviewDTO(GroupPaymentReviewDTO.Status.UNKNOWN, null);
        }
        Decision decision = checkPayment(orderId, snapshot.getPaymentDeadlineAt());
        if (decision.status() != PaymentDecisionProvider.Status.PAID) {
            var status = decision.status() == PaymentDecisionProvider.Status.UNPAID
                    ? GroupPaymentReviewDTO.Status.SETTLED : GroupPaymentReviewDTO.Status.UNKNOWN;
            return new GroupPaymentReviewDTO(status, null);
        }
        return new TransactionTemplate(transactionManager).execute(ignored -> {
            Order current = orderDomainService.getOrderForUpdate(orderId);
            applyPaymentSuccess(current, decision.paidAt(), decision.amount());
            return Constants.OrderStatus.WAIT_GROUP.equals(current.getStatus())
                    ? new GroupPaymentReviewDTO(GroupPaymentReviewDTO.Status.PAID, decision.paidAt())
                    : new GroupPaymentReviewDTO(GroupPaymentReviewDTO.Status.SETTLED, null);
        });
    }

    private Decision checkPayment(Long orderId, long deadline) {
        try {
            return Objects.requireNonNull(paymentDecisions.query(orderId, deadline));
        } catch (RuntimeException failure) {
            log.warn("event=order.payment_review.retry orderId={} type={}", orderId, failure.getClass().getSimpleName());
            return new Decision(PaymentDecisionProvider.Status.UNKNOWN, null, null, null, null);
        }
    }

    private boolean awaitingPayment(Order order, String expectedStatus) {
        return Constants.OrderStatus.CREATED.equals(order.getStatus())
                && (expectedStatus == null || expectedStatus.equals(order.getStatus()));
    }

    private void startSystemRefund(Order order, String reason) {
        if (!order.startSystemRefund(reason)) return;
        saveAndPublishSystemRefund(order);
    }

    private void saveAndPublishSystemRefund(Order order) {
        orders.saveSystemRefund(order);
        String key = order.getId().toString();
        var command = new RefundPaymentCommand(order.getSystemRefundNo(), "ORDER", order.getId(),
                payableAmount(order), order.getSystemRefundReason(), order.getSystemRefundVersion(), System.currentTimeMillis());
        messagePublisher.publish(Constants.MqTopic.PAYMENT_COMMAND, Constants.MqTag.REFUND_PAYMENT, command,
                key, "RefundPayment:" + command.getRefundNo() + ":" + command.getRefundVersion(), key);
    }

    public List<SystemRefundDTO> listFailedSystemRefunds(ListFailedSystemRefundsRequestDTO request) {
        long afterOrderId = request == null || request.getAfterOrderId() == null ? 0 : request.getAfterOrderId();
        int limit = request == null || request.getLimit() == null ? 20 : request.getLimit();
        if (afterOrderId < 0 || limit < 1 || limit > 100) {
            throw failure(ResponseCode.INVALID_PARAMETER);
        }
        return orders.findFailedSystemRefunds(afterOrderId, limit).stream()
                .map(order -> SystemRefundDTO.builder().orderId(order.getId()).userId(order.getUserId())
                        .refundAmount(payableAmount(order)).refundNo(order.getSystemRefundNo())
                        .refundVersion(order.getSystemRefundVersion()).reason(order.getSystemRefundReason())
                        .updateTime(order.getUpdateTime()).build())
                .toList();
    }

    @Transactional
    public void retrySystemRefund(RetrySystemRefundCommandDTO request) {
        if (request == null || request.getOrderId() == null || request.getOrderId() <= 0
                || request.getExpectedVersion() == null || request.getExpectedVersion() <= 0) {
            throw failure(ResponseCode.INVALID_PARAMETER);
        }
        Order order = orderDomainService.getOrderForUpdate(request.getOrderId());
        if (!order.retrySystemRefund(request.getExpectedVersion())) {
            throw failure(ResponseCode.ORDER_STATUS_INVALID);
        }
        saveAndPublishSystemRefund(order);
    }

    @Transactional
    public void handlePaymentRefunded(PaymentRefundedEventMessage event) {
        if (!"ORDER".equals(event.getRefundSource())) return;
        Order order = orderDomainService.getOrderForUpdate(event.getOrderId());
        order.assertSystemRefundMatches(event.getRefundNo(), event.getRefundAmount());
        if (!order.recordSystemRefundSuccess()) return;
        orders.saveSystemRefund(order);
        if (Constants.OrderStatus.CLOSED.equals(order.getStatus())) {
            publishGroupMemberRefund(order, event.getRefundNo());
        }
    }

    @Transactional
    public void handlePaymentRefundFailed(PaymentRefundFailedEventMessage event) {
        if (!"ORDER".equals(event.getRefundSource())) return;
        Order order = orderDomainService.getOrderForUpdate(event.getOrderId());
        order.assertSystemRefundMatches(event.getRefundNo(), event.getRefundAmount());
        if (order.recordSystemRefundFailure(event.getRefundVersion())) {
            orders.saveSystemRefund(order);
        }
    }

    private static Long payableAmount(Order order) {
        return order.getPayableAmount() == null ? order.getAmount() : order.getPayableAmount();
    }

    private static AppException failure(ResponseCode responseCode) {
        return new AppException(responseCode.getCode(), responseCode.getInfo(), responseCode.getCategory());
    }

    @Transactional
    public void markShipped(FulfillmentShippedEventMessage message) {
        Long orderId = message.getOrderId();
        orderDomainService.markShipped(orderId);
    }

    @Transactional
    public void markArrived(FulfillmentArrivedEventMessage message) {
        Long orderId = message.getOrderId();
        orderDomainService.markArrived(orderId);
    }

    @Transactional
    public void markReceived(Long orderId) {
        orderDomainService.markReceived(orderId);
    }

    @Transactional
    public void handleRefundStatusChanged(RefundStatusChangedEventMessage event) {
        if (event.getOrderId() == null || event.getRefundId() == null || event.getRefundNo() == null
                || event.getRefundVersion() <= 0
                || event.getUserId() == null || event.getRefundAmount() == null || event.getRefundStatus() == null
                || !("BEFORE_SHIPMENT_REFUND".equals(event.getRefundType()) || "RETURN_AND_REFUND".equals(event.getRefundType()))) {
            throw new IllegalArgumentException("售后事件缺少订单、退款标识或版本");
        }
        Order order = orderDomainService.getOrderForUpdate(event.getOrderId());
        if (!Objects.equals(order.getUserId(), event.getUserId())
                || !Objects.equals(payableAmount(order), event.getRefundAmount())) {
            throw new IllegalArgumentException("售后事件与订单归属或金额不一致");
        }
        if (order.getRefundVersion() >= event.getRefundVersion()) return;

        String afterSalesStatus = switch (event.getRefundStatus()) {
            case "WAIT_CANCEL_FULFILLMENT", "APPLIED", "APPROVED", "RETURN_SHIPPED" -> "PROCESSING";
            case "CANCEL_REJECTED", "REJECTED" -> "REJECTED";
            case "REFUNDING", "FAILED" -> event.getRefundStatus();
            case "SUCCESS" -> "REFUNDED";
            default -> throw new IllegalArgumentException("未知售后状态 " + event.getRefundStatus());
        };
        boolean beforeShipment = "BEFORE_SHIPMENT_REFUND".equals(event.getRefundType());
        boolean refundAuthorized = isRefundAuthorized(afterSalesStatus);
        if (refundAuthorized && event.getRestock() == null) {
            throw new IllegalArgumentException("售后进入退款执行阶段时必须携带入库决定");
        }
        if (beforeShipment && refundAuthorized) {
            closeBeforeShipment(order);
        }
        // 成功或失败事件可能先到，第一条证明售后已获准退款的消息负责归还资源。
        boolean restoreResources = refundAuthorized && !isRefundAuthorized(order.getAfterSalesStatus());
        if (orders.updateAfterSales(order.getId(), event.getRefundVersion(), afterSalesStatus) != 1) return;
        if (restoreResources) {
            publishInventoryAndCouponRestoration(order, event.getRefundNo(), event.getRestock());
        }
        if ("REFUNDED".equals(afterSalesStatus)) {
            publishGroupMemberRefund(order, event.getRefundNo());
        }
    }

    private boolean isRefundAuthorized(String afterSalesStatus) {
        return "REFUNDING".equals(afterSalesStatus) || "REFUNDED".equals(afterSalesStatus)
                || "FAILED".equals(afterSalesStatus);
    }

    private void closeBeforeShipment(Order order) {
        if (Constants.OrderStatus.CLOSED.equals(order.getStatus())) return;
        if (orders.casUpdateStatus(order.getId(), Constants.OrderStatus.WAIT_SHIP, Constants.OrderStatus.CLOSED) != 1) {
            throw new IllegalStateException("取消履约结果与订单状态不一致 orderId=" + order.getId());
        }
    }

    private void publishInventoryAndCouponRestoration(Order order, String refundNo, boolean restock) {
        String key = order.getId().toString();
        messagePublisher.publish(Constants.MqTopic.INVENTORY_COMMAND, Constants.MqTag.REVERSE_ORDER_INVENTORY,
                ReverseOrderInventoryCommand.builder().refundNo(refundNo).orderId(order.getId()).restock(restock).build(),
                key, "ReverseOrderInventory:" + refundNo + ":" + key, null);
        publishRestoreCoupon(order, refundNo);
    }

    private void publishGroupMemberRefund(Order order, String refundNo) {
        if (!order.isGroupBuy() || order.getTeamMemberId() == null) return;
        String key = order.getId().toString();
        messagePublisher.publish(Constants.MqTopic.GROUPBUY_COMMAND, Constants.MqTag.REFUND_GROUP_MEMBER,
                RefundGroupMemberCommand.builder().refundNo(refundNo).orderId(order.getId())
                        .reason("ORDER_REFUNDED").build(),
                key, "RefundGroupMember:" + refundNo + ":" + key, null);
    }

    // ===== 私有的 Outbox 发布封装（全部补齐 businessKey/dedupKey，禁止全 null） =====

    private void publishMarkOrderInventorySold(Order order) {
        messagePublisher.publish(Constants.MqTopic.INVENTORY_COMMAND, Constants.MqTag.MARK_ORDER_INVENTORY_SOLD,
                MarkOrderInventorySoldCommand.builder().orderId(order.getId()).build(),
                String.valueOf(order.getId()),
                "MarkOrderInventorySold:" + order.getId(),
                null);
    }

    private void publishReleaseOrderInventory(Order order, String reason) {
        messagePublisher.publish(Constants.MqTopic.INVENTORY_COMMAND, Constants.MqTag.RELEASE_ORDER_INVENTORY,
                ReleaseOrderInventoryCommand.builder().orderId(order.getId()).reason(reason).build(),
                String.valueOf(order.getId()),
                "ReleaseOrderInventory:" + order.getId(),
                null);
    }

    private void publishCreateFulfillment(Order order) {
        var address = Objects.requireNonNull(order.getShippingAddress(), "订单未冻结收货地址");
        var snapshot = new CreateFulfillmentCommand.Address(address.getReceiverName(), address.getReceiverPhone(),
                address.getProvince(), address.getCity(), address.getDistrict(), address.getDetailAddress());
        var items = order.getItems().stream()
                .map(item -> new CreateFulfillmentCommand.Item(item.getSkuId(), item.getQuantity())).toList();
        messagePublisher.publish(Constants.MqTopic.FULFILLMENT_COMMAND, Constants.MqTag.CREATE_FULFILLMENT,
                new CreateFulfillmentCommand(order.getId(), order.getUserId(), snapshot, items),
                String.valueOf(order.getId()),
                "CreateFulfillment:" + order.getId(),
                null);
    }

    private void publishMarkGroupMemberPaid(Order order, Long paidAt) {
        messagePublisher.publish(Constants.MqTopic.GROUPBUY_COMMAND, Constants.MqTag.MARK_GROUP_MEMBER_PAID,
                MarkGroupMemberPaidCommand.builder().orderId(order.getId()).paidAt(paidAt).build(),
                String.valueOf(order.getId()),
                "MarkGroupMemberPaid:" + order.getId(),
                null);
    }

    private void publishCancelGroupMember(Order order, String reason) {
        if (!order.isGroupBuy() || order.getTeamMemberId() == null) {
            return;
        }
        messagePublisher.publish(Constants.MqTopic.GROUPBUY_COMMAND, Constants.MqTag.CANCEL_GROUP_MEMBER,
                CancelGroupMemberCommand.builder().orderId(order.getId()).reason(reason).build(),
                String.valueOf(order.getId()),
                "CancelGroupMember:" + order.getId(),
                null);
    }

    /** v2.1：支付成功有券 → 核销（marketing-command-topic:UseCoupon） */
    private void publishUseCoupon(Order order) {
        if (order.getUserCouponId() == null) {
            return;
        }
        messagePublisher.publish(Constants.MqTopic.MARKETING_COMMAND, Constants.MqTag.USE_COUPON,
                UseCouponCommand.builder()
                        .orderId(order.getId()).usedAt(System.currentTimeMillis())
                        .build(),
                String.valueOf(order.getId()),
                "UseCoupon:" + order.getId(),
                null);
    }

    /** v2.1：取消/超时释放券（marketing-command-topic:ReleaseCoupon） */
    private void publishReleaseCoupon(Order order, String reason) {
        if (order.getUserCouponId() == null) {
            return;
        }
        messagePublisher.publish(Constants.MqTopic.MARKETING_COMMAND,
                Constants.MqTag.RELEASE_COUPON,
                ReleaseCouponCommand.builder()
                        .orderId(order.getId())
                        .reason(reason)
                        .build(),
                String.valueOf(order.getId()),
                "ReleaseCoupon:" + order.getId(),
                null);
    }

    /** 已确认取消履约或收到退货后，按原退款流水恢复优惠券。 */
    private void publishRestoreCoupon(Order order, String refundNo) {
        if (order.getUserCouponId() == null) {
            return;
        }
        messagePublisher.publish(Constants.MqTopic.MARKETING_COMMAND, Constants.MqTag.RESTORE_COUPON,
                RestoreCouponCommand.builder()
                        .refundNo(refundNo).orderId(order.getId()).reason("ORDER_REVERSED")
                        .build(),
                String.valueOf(order.getId()),
                "RestoreCoupon:" + refundNo + ":" + order.getId(),
                null);
    }

    /** 普通单付款、拼团单成团都只在第一次进入待发货时执行。 */
    private void enterWaitShip(Order order) {
        publishMarkOrderInventorySold(order);
        publishCreateFulfillment(order);
        messagePublisher.publish(Constants.MqTopic.ORDER_EVENT, Constants.MqTag.ORDER_READY_TO_SHIP,
                OrderReadyToShipEvent.builder()
                        .orderId(order.getId()).spuId(order.getSpuId())
                        .activityId(order.getActivityId()).orderType(order.getOrderType())
                        .totalQuantity(totalQuantity(order)).occurredAt(System.currentTimeMillis())
                        .build(),
                String.valueOf(order.getId()),
                "OrderReadyToShip:" + order.getId(),
                null);
    }

    /** 销量总件数：优先 items 求和，兼容单 SKU 旧列 */
    private int totalQuantity(Order o) {
        if (o.getItems() != null && !o.getItems().isEmpty()) {
            int sum = 0;
            for (OrderItem it : o.getItems()) {
                sum += it.getQuantity();
            }
            return sum;
        }
        return o.getQuantity() == null ? 0 : o.getQuantity();
    }

    private OrderDTO toOrderDTO(Order o) {
        return OrderDTO.builder()
                .orderId(o.getId()).orderNo(o.getOrderNo()).requestId(o.getRequestId()).userId(o.getUserId())
                .orderType(o.getOrderType()).spuId(o.getSpuId()).skuId(o.getSkuId())
                .activityId(o.getActivityId()).teamId(o.getTeamId()).teamMemberId(o.getTeamMemberId())
                .quantity(o.getQuantity()).amount(o.getAmount())
                .payableAmount(o.getPayableAmount()).originalAmount(o.getOriginalAmount())
                .activityDiscountAmount(o.getActivityDiscountAmount()).couponDiscountAmount(o.getCouponDiscountAmount())
                .addressId(o.getAddressId())
                .paymentDeadlineAt(o.getPaymentDeadlineAt()).status(o.getStatus()).afterSalesStatus(o.getAfterSalesStatus())
                .systemRefundStatus(o.getSystemRefundStatus()).createTime(o.getCreateTime()).updateTime(o.getUpdateTime())
                .build();
    }

    private OrderDTO toOrderDTOWithItems(Order o) {
        OrderDTO dto = toOrderDTO(o);
        if (o.getItems() != null) {
            List<OrderItemDTO> itemDtos = new ArrayList<>();
            for (OrderItem it : o.getItems()) {
                itemDtos.add(OrderItemDTO.builder()
                        .skuId(it.getSkuId()).quantity(it.getQuantity())
                        .spuName(it.getSpuName()).image(it.getImage()).specDescription(it.getSpecDescription())
                        .originalUnitPrice(it.getOriginalUnitPrice()).dealUnitPrice(it.getDealUnitPrice())
                        .originalSubtotal(it.getOriginalSubtotal())
                        .activityDiscountSubtotal(it.getActivityDiscountSubtotal())
                        .dealSubtotal(it.getDealSubtotal()).build());
            }
            dto.setItems(itemDtos);
        }
        return dto;
    }
}
