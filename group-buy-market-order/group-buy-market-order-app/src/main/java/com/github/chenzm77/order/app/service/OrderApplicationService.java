package com.github.chenzm77.order.app.service;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.order.api.v1_0_0.dto.*;
import com.github.chenzm77.order.app.integration.inbound.command.CancelUnpaidOrderCommandMessage;
import com.github.chenzm77.order.app.integration.inbound.event.FulfillmentArrivedEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.FulfillmentShippedEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.PaymentSucceededEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.RefundAppliedEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.RefundApprovedEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.RefundRejectedEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.RefundSucceededEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.TeamClosedEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.TeamSucceededEventMessage;
import com.github.chenzm77.order.app.integration.outbound.command.CancelGroupMemberCommand;
import com.github.chenzm77.order.app.integration.outbound.command.ConfirmInventoryCommand;
import com.github.chenzm77.order.app.integration.outbound.command.CreateFulfillmentCommand;
import com.github.chenzm77.order.app.integration.outbound.command.CreateSystemRefundCommand;
import com.github.chenzm77.order.app.integration.outbound.command.MarkGroupMemberPaidCommand;
import com.github.chenzm77.order.app.integration.outbound.command.ReceiveFulfillmentCommand;
import com.github.chenzm77.order.app.integration.outbound.command.RefundFulfillmentCommand;
import com.github.chenzm77.order.app.integration.outbound.command.RefundGroupMemberCommand;
import com.github.chenzm77.order.app.integration.outbound.command.RefundInventoryCommand;
import com.github.chenzm77.order.app.integration.outbound.command.ReleaseCouponCommand;
import com.github.chenzm77.order.app.integration.outbound.command.ReleaseInventoryCommand;
import com.github.chenzm77.order.app.integration.outbound.command.RestoreCouponCommand;
import com.github.chenzm77.order.app.integration.outbound.command.UseCouponCommand;
import com.github.chenzm77.order.app.integration.outbound.event.OrderReadyToShipEvent;
import com.github.chenzm77.order.app.integration.outbound.event.OrderRefundedEvent;
import com.github.chenzm77.order.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.order.app.port.OrderCreationProcessRepository;
import com.github.chenzm77.order.app.process.OrderCreationTccProcess;
import com.github.chenzm77.order.app.process.model.OrderCreationProcessState;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.order.model.entity.OrderItem;
import com.github.chenzm77.order.domain.order.model.valueobject.OrderStateTransition;
import com.github.chenzm77.order.domain.service.OrderDomainService;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.enums.ResponseCode;
import jakarta.annotation.Resource;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
public class OrderApplicationService {

    @Resource
    private OrderDomainService orderDomainService;

    @Resource
    private PlatformTransactionManager transactionManager;

    @Resource
    private IntegrationMessagePublisher messagePublisher;

    @Resource
    private OrderCreationProcessRepository processRepository;

    @Resource
    private OrderCreationTccProcess orderCreationTccProcess;

    /** 整条消息不共用事务；每个订单独立提交，失败项在 MQ 重试时由业务幂等兜底。 */
    public void handleTeamClosed(TeamClosedEventMessage m) {
        TransactionTemplate transactions = new TransactionTemplate(transactionManager);
        List<Long> cancelIds = distinctNonNull(m.getCancelOrderIds());
        List<Long> refundIds = distinctNonNull(m.getRefundOrderIds());

        // 两个列表不可有交集；有交集时记录并抛异常（避免同一订单被取消又被退款）
        Set<Long> cancelSet = new HashSet<>(cancelIds);
        List<Long> overlap = refundIds.stream().filter(cancelSet::contains).collect(Collectors.toList());
        if (!overlap.isEmpty()) {
            throw new IllegalArgumentException("TeamClosed cancelOrderIds 与 refundOrderIds 存在交集: " + overlap);
        }

        List<Throwable> failures = new ArrayList<>();
        for (Long orderId : cancelIds) {
            try {
                transactions.executeWithoutResult(status -> handleTimeoutCancel(orderId));
            } catch (Throwable e) {
                failures.add(e);
                log.error("TeamClosed cancel item failed, teamId={}, orderId={}", m.getTeamId(), orderId, e);
            }
        }
        for (Long orderId : refundIds) {
            try {
                transactions.executeWithoutResult(status -> handleTeamFailedRefund(orderId));
            } catch (Throwable e) {
                failures.add(e);
                log.error("TeamClosed refund item failed, teamId={}, orderId={}", m.getTeamId(), orderId, e);
            }
        }
        if (!failures.isEmpty()) {
            throw new RuntimeException("TeamClosed contains failed order items", failures.get(0));
        }
    }

    private List<Long> distinctNonNull(List<Long> ids) {
        if (ids == null) {
            return new ArrayList<>();
        }
        return ids.stream().filter(Objects::nonNull).distinct().collect(Collectors.toList());
    }

    /** 整条消息不共用事务；每个订单独立提交，失败项在 MQ 重试时由业务幂等兜底。 */
    public void handleTeamSucceeded(TeamSucceededEventMessage m) {
        TransactionTemplate transactions = new TransactionTemplate(transactionManager);
        if (m.getOrderIds() == null) {
            throw new IllegalArgumentException("TeamSucceeded 缺少 orderIds");
        }
        List<Long> orderIds = m.getOrderIds().stream()
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (orderIds.isEmpty()) {
            return;
        }
        List<Throwable> failures = new ArrayList<>();
        for (Long orderId : orderIds) {
            try {
                transactions.executeWithoutResult(status -> handleGroupSuccessForOrder(orderId));
            } catch (Throwable e) {
                failures.add(e);
                log.error("TeamSucceeded item failed, teamId={}, orderId={}", m.getTeamId(), orderId, e);
            }
        }
        if (!failures.isEmpty()) {
            throw new RuntimeException("TeamSucceeded contains failed order items", failures.get(0));
        }
    }

    public CreateOrderResponseDTO createOrder(CreateOrderCommandDTO request, Long userId) {
        // v2.1 TCC：Process/lease/顺序 Try/Commit-Abort（替代旧 Saga 编排）
        return orderCreationTccProcess.createOrder(request, userId);
    }

    public OrderDTO queryOrder(QueryOrderRequestDTO request, Long userId) {
        Long orderId = request.getOrderId();
        Order order = orderDomainService.getUserOrder(orderId, userId);
        return toOrderDTOWithItems(order);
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
        Order order = r.getOrder();
        publishReleaseInventory(order, "USER_CANCEL");
        publishCancelGroupMember(order, "USER_CANCEL");
        publishReleaseCoupon(order, "USER_CANCEL");
    }

    @Transactional
    public void handlePaymentSuccess(PaymentSucceededEventMessage message) {
        Long orderId = message.getOrderId();
        Long paidAt = message.getPaidAt();
        OrderStateTransition r = orderDomainService.handlePaymentSuccess(orderId);
        if (!r.isChanged()) {
            return; // 已推进/重复支付：幂等 no-op，不重复写下游 Outbox
        }
        Order order = r.getOrder();
        if (order.isGroupBuy()) {
            publishMarkGroupMemberPaid(order, paidAt);
        } else {
            publishConfirmInventory(order);
            publishCreateFulfillment(order);
            // v2.1：进入 WAIT_SHIP 发布销售事实
            enterWaitShip(order.getId());
        }
        publishUseCoupon(order);
    }

    @Transactional
    public void handleGroupSuccessForOrder(Long orderId) {
        OrderStateTransition r = orderDomainService.handleGroupSuccessForOrder(orderId);
        if (!r.isChanged()) {
            return; // 已成团/更后：幂等 no-op
        }
        Order order = r.getOrder();
        publishConfirmInventory(order);
        publishCreateFulfillment(order);
        // v2.1：进入 WAIT_SHIP 发布销售事实
        enterWaitShip(order.getId());
    }

    /** 未支付订单超时取消（延时关单 / TeamClosed.cancelOrderIds）：仅 CREATED 可取消，其他状态 no-op */
    @Transactional
    public void handleTimeoutCancel(Long orderId) {
        OrderStateTransition r = orderDomainService.handleTeamTimeout(orderId);
        if (!r.isChanged()) {
            return;
        }
        Order order = r.getOrder();
        if (!Constants.OrderStatus.CANCELLED.equals(order.getStatus())) {
            return; // 走到 REFUNDING（上游误判）不在此处理退款
        }
        publishReleaseInventory(order, "TIMEOUT_CANCEL");
        publishCancelGroupMember(order, "TIMEOUT_CANCEL");
        publishReleaseCoupon(order, "TIMEOUT_CANCEL");
    }

    /** 未支付超时延时消息入口：校验 deadlineAt/expectedStatus，未到截止或状态不匹配则 no-op/重试 */
    @Transactional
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
        Order order = orderDomainService.getOrder(orderId);
        if (expectedStatus != null && !expectedStatus.equals(order.getStatus())) {
            // 订单已支付/已取消等：不再取消，no-op
            return;
        }
        handleTimeoutCancel(orderId);
    }

    /** 拼团失败已支付订单：进入 REFUNDING 并创建系统退款（refund.command.topic:CreateSystemRefund） */
    @Transactional
    public void handleTeamFailedRefund(Long orderId) {
        OrderStateTransition r = orderDomainService.handleTeamTimeout(orderId);
        if (!r.isChanged()) {
            return;
        }
        Order order = r.getOrder();
        if (!Constants.OrderStatus.REFUNDING.equals(order.getStatus())) {
            return;
        }
        messagePublisher.publish(Constants.MqTopic.REFUND_COMMAND, Constants.MqTag.CREATE_SYSTEM_REFUND,
                CreateSystemRefundCommand.builder()
                        .requestId("SYS_REFUND:" + order.getId())
                        .orderId(order.getId())
                        .userId(order.getUserId())
                        .refundAmount(order.getPayableAmount() != null ? order.getPayableAmount() : order.getAmount())
                        .reason("TEAM_TIMEOUT_REFUND")
                        .sourceBizId(String.valueOf(order.getId()))
                        .build(),
                String.valueOf(order.getId()),
                "CreateSystemRefund:SYS_REFUND:" + order.getId(),
                null);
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
        OrderStateTransition r = orderDomainService.markReceived(orderId);
        if (!r.isChanged()) {
            return; // 已收货：幂等 no-op，不重复发 ReceiveFulfillment
        }
        // v2.1：通知履约确认收货（fulfillment.command.topic:ReceiveFulfillment）
        messagePublisher.publish(Constants.MqTopic.FULFILLMENT_COMMAND, Constants.MqTag.RECEIVE_FULFILLMENT,
                ReceiveFulfillmentCommand.builder()
                        .orderId(orderId)
                        .receivedAt(System.currentTimeMillis())
                        .build(),
                String.valueOf(orderId),
                "ReceiveFulfillment:" + orderId,
                null);
    }

    @Transactional
    public void markRefundApplying(RefundAppliedEventMessage message) {
        Long orderId = message.getOrderId();
        orderDomainService.markRefundApplying(orderId);
    }

    @Transactional
    public void markRefunding(RefundApprovedEventMessage message) {
        Long orderId = message.getOrderId();
        orderDomainService.markRefunding(orderId);
    }

    @Transactional
    public void markRefundRejected(RefundRejectedEventMessage message) {
        Long orderId = message.getOrderId();
        orderDomainService.markRefundRejected(orderId);
    }

    /** 退款成功后由订单服务统一中转库存、拼团、履约、券 */
    @Transactional
    public void handleRefundSucceeded(RefundSucceededEventMessage message) {
        Long orderId = message.getOrderId();
        String refundId = message.getRefundId();
        OrderStateTransition r = orderDomainService.markRefunded(orderId);
        if (!r.isChanged()) {
            return; // 已退款：幂等 no-op，不重复写五类退款 Outbox
        }
        Order order = r.getOrder();
        messagePublisher.publish(Constants.MqTopic.ORDER_EVENT, Constants.MqTag.ORDER_REFUNDED,
                OrderRefundedEvent.builder()
                        .refundId(refundId).orderId(order.getId()).spuId(order.getSpuId())
                        .activityId(order.getActivityId()).orderType(order.getOrderType())
                        .totalQuantity(totalQuantity(order)).occurredAt(System.currentTimeMillis())
                        .build(),
                String.valueOf(order.getId()),
                "OrderRefunded:" + refundId + ":" + order.getId(),
                null);
        messagePublisher.publish(Constants.MqTopic.INVENTORY_COMMAND, Constants.MqTag.REFUND_INVENTORY,
                RefundInventoryCommand.builder().refundId(refundId).orderId(order.getId()).build(),
                String.valueOf(order.getId()),
                "RefundInventory:" + refundId + ":" + order.getId(),
                null);
        if (order.isGroupBuy() && order.getTeamMemberId() != null) {
            messagePublisher.publish(Constants.MqTopic.GROUPBUY_COMMAND, Constants.MqTag.REFUND_GROUP_MEMBER,
                    RefundGroupMemberCommand.builder()
                            .refundId(refundId).orderId(order.getId()).reason("ORDER_REFUNDED")
                            .build(),
                    String.valueOf(order.getId()),
                    "RefundGroupMember:" + refundId + ":" + order.getId(),
                    null);
        }
        messagePublisher.publish(Constants.MqTopic.FULFILLMENT_COMMAND, Constants.MqTag.REFUND_FULFILLMENT,
                RefundFulfillmentCommand.builder()
                        .refundId(refundId).orderId(order.getId()).reason("ORDER_REFUNDED")
                        .build(),
                String.valueOf(order.getId()),
                "RefundFulfillment:" + refundId + ":" + order.getId(),
                null);
        publishRestoreCoupon(order, refundId);
    }

    // ===== 私有的 Outbox 发布封装（全部补齐 businessKey/dedupKey，禁止全 null） =====

    private void publishConfirmInventory(Order order) {
        messagePublisher.publish(Constants.MqTopic.INVENTORY_COMMAND, Constants.MqTag.CONFIRM_INVENTORY,
                ConfirmInventoryCommand.builder().orderId(order.getId()).build(),
                String.valueOf(order.getId()),
                "ConfirmInventory:" + order.getId(),
                null);
    }

    private void publishReleaseInventory(Order order, String reason) {
        messagePublisher.publish(Constants.MqTopic.INVENTORY_COMMAND, Constants.MqTag.RELEASE_INVENTORY,
                ReleaseInventoryCommand.builder().orderId(order.getId()).reason(reason).build(),
                String.valueOf(order.getId()),
                "ReleaseInventory:" + order.getId(),
                null);
    }

    private void publishCreateFulfillment(Order order) {
        messagePublisher.publish(Constants.MqTopic.FULFILLMENT_COMMAND, Constants.MqTag.CREATE_FULFILLMENT,
                CreateFulfillmentCommand.builder().orderId(order.getId()).build(),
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

    /** v2.1：支付成功有券 → 核销（marketing.command.topic:UseCoupon） */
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

    /** v2.1：取消/超时释放券（marketing.command.topic:ReleaseCoupon） */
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

    /** v2.1：退款成功恢复券（marketing.command.topic:RestoreCoupon，refundId 幂等） */
    private void publishRestoreCoupon(Order order, String refundId) {
        if (order.getUserCouponId() == null) {
            return;
        }
        messagePublisher.publish(Constants.MqTopic.MARKETING_COMMAND, Constants.MqTag.RESTORE_COUPON,
                RestoreCouponCommand.builder()
                        .refundId(refundId).orderId(order.getId()).reason("ORDER_REFUNDED")
                        .build(),
                String.valueOf(order.getId()),
                "RestoreCoupon:" + refundId + ":" + order.getId(),
                null);
    }

    /** v2.1：订单首次进入 WAIT_SHIP 的唯一入口，发布 OrderReadyToShip（仅 changed 时调用） */
    private void enterWaitShip(Long orderId) {
        Order order = orderDomainService.getOrder(orderId);
        if (!Constants.OrderStatus.WAIT_SHIP.equals(order.getStatus())) {
            return;
        }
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
                .status(o.getStatus()).createTime(o.getCreateTime()).updateTime(o.getUpdateTime())
                .build();
    }

    private OrderDTO toOrderDTOWithItems(Order o) {
        OrderDTO dto = toOrderDTO(o);
        if (o.getItems() != null) {
            List<OrderItemDTO> itemDtos = new ArrayList<>();
            for (OrderItem it : o.getItems()) {
                itemDtos.add(OrderItemDTO.builder()
                        .skuId(it.getSkuId()).quantity(it.getQuantity())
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
