package com.github.chenzm77.order.domain.order.service.impl;

import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.order.repository.OrderRepository;
import com.github.chenzm77.order.domain.order.service.OrderDomainService;
import com.github.chenzm77.order.domain.order.model.valueobject.OrderStateTransition;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * 订单领域服务：所有状态迁移均以"首次 CAS 成功"为副作用开关。
 * 每个方法表达三类结果：
 *   1) changed=true：本次首次完成状态变化，Application 才能写入下游 Outbox；
 *   2) 已处于目标状态或更后状态：幂等 changed=false，Application 直接返回；
 *   3) 当前状态未来可由前序消息推进，或 CAS 并发失败：抛异常，交给 RocketMQ 重试。
 * 履约/退款采用单调投影（后继事实证明前继已发生），不依赖 Broker 顺序，乱序不丢失、不倒退。
 */
@Slf4j
@Service
public class OrderDomainServiceImpl implements OrderDomainService {

    @Resource
    private OrderRepository orderRepository;
    private static final Set<String> PAID_OR_AFTER = statusSet(
            Constants.OrderStatus.WAIT_GROUP, Constants.OrderStatus.WAIT_SHIP,
            Constants.OrderStatus.SHIPPED, Constants.OrderStatus.ARRIVED,
            Constants.OrderStatus.RECEIVED, Constants.OrderStatus.REFUND_APPLYING,
            Constants.OrderStatus.REFUND_REJECTED, Constants.OrderStatus.REFUNDING,
            Constants.OrderStatus.REFUNDED, Constants.OrderStatus.CLOSED);
    private static final Set<String> WAIT_SHIP_OR_AFTER = statusSet(
            Constants.OrderStatus.WAIT_SHIP, Constants.OrderStatus.SHIPPED,
            Constants.OrderStatus.ARRIVED, Constants.OrderStatus.RECEIVED,
            Constants.OrderStatus.REFUND_APPLYING, Constants.OrderStatus.REFUND_REJECTED,
            Constants.OrderStatus.REFUNDING, Constants.OrderStatus.REFUNDED,
            Constants.OrderStatus.CANCELLED, Constants.OrderStatus.CREATE_FAILED,
            Constants.OrderStatus.CLOSED);
    private static final Set<String> SHIPPED_OR_AFTER = statusSet(
            Constants.OrderStatus.SHIPPED, Constants.OrderStatus.ARRIVED,
            Constants.OrderStatus.RECEIVED, Constants.OrderStatus.REFUND_APPLYING,
            Constants.OrderStatus.REFUND_REJECTED, Constants.OrderStatus.REFUNDING,
            Constants.OrderStatus.REFUNDED, Constants.OrderStatus.CANCELLED,
            Constants.OrderStatus.CREATE_FAILED, Constants.OrderStatus.CLOSED);
    private static final Set<String> ARRIVED_OR_AFTER = statusSet(
            Constants.OrderStatus.ARRIVED, Constants.OrderStatus.RECEIVED,
            Constants.OrderStatus.REFUND_APPLYING, Constants.OrderStatus.REFUND_REJECTED,
            Constants.OrderStatus.REFUNDING, Constants.OrderStatus.REFUNDED,
            Constants.OrderStatus.CANCELLED, Constants.OrderStatus.CREATE_FAILED,
            Constants.OrderStatus.CLOSED);
    private static final Set<String> RECEIVED_OR_AFTER = statusSet(
            Constants.OrderStatus.RECEIVED, Constants.OrderStatus.REFUND_APPLYING,
            Constants.OrderStatus.REFUND_REJECTED, Constants.OrderStatus.REFUNDING,
            Constants.OrderStatus.REFUNDED, Constants.OrderStatus.CANCELLED,
            Constants.OrderStatus.CREATE_FAILED, Constants.OrderStatus.CLOSED);
    private static final Set<String> REFUND_APPLYING_OR_AFTER = statusSet(
            Constants.OrderStatus.REFUND_APPLYING, Constants.OrderStatus.REFUND_REJECTED,
            Constants.OrderStatus.REFUNDING, Constants.OrderStatus.REFUNDED,
            Constants.OrderStatus.CANCELLED, Constants.OrderStatus.CREATE_FAILED,
            Constants.OrderStatus.CLOSED);
    private static final Set<String> REFUNDING_OR_AFTER = statusSet(
            Constants.OrderStatus.REFUND_REJECTED, Constants.OrderStatus.REFUNDING,
            Constants.OrderStatus.REFUNDED, Constants.OrderStatus.CANCELLED,
            Constants.OrderStatus.CREATE_FAILED, Constants.OrderStatus.CLOSED);
    private static final Set<String> REFUND_REJECTED_OR_AFTER = statusSet(
            Constants.OrderStatus.REFUND_REJECTED, Constants.OrderStatus.REFUNDING,
            Constants.OrderStatus.REFUNDED, Constants.OrderStatus.CANCELLED,
            Constants.OrderStatus.CREATE_FAILED, Constants.OrderStatus.CLOSED);
    private static final Set<String> REFUNDED_OR_AFTER = statusSet(
            Constants.OrderStatus.REFUNDED, Constants.OrderStatus.CANCELLED,
            Constants.OrderStatus.CREATE_FAILED, Constants.OrderStatus.CLOSED);

    @Override
    public Order getOrder(Long orderId) {
        Order order = orderRepository.findById(orderId);
        log.debug("event=order.queried orderId={} found={}", orderId, order != null);
        if (order == null)
            throw new AppException(
                    ResponseCode.ORDER_NOT_FOUND.getCode(),
                    ResponseCode.ORDER_NOT_FOUND.getInfo(),
                    ResponseCode.ORDER_NOT_FOUND.getCategory());
        return order;
    }

    @Override
    public Order getOrderForUpdate(Long orderId) {
        Order order = orderRepository.findByIdForUpdate(orderId);
        log.debug("event=order.queried orderId={} found={}", orderId, order != null);
        if (order == null)
            throw new AppException(
                    ResponseCode.ORDER_NOT_FOUND.getCode(),
                    ResponseCode.ORDER_NOT_FOUND.getInfo(),
                    ResponseCode.ORDER_NOT_FOUND.getCategory());
        return order;
    }

    @Override
    public Order getUserOrder(Long orderId, Long userId) {
        Order order = getOrder(orderId);
        order.assertOwner(userId);
        return order;
    }

    @Override
    public OrderStateTransition cancelOrder(Long orderId, Long userId) {
        Order order = getOrder(orderId);
        order.assertOwner(userId);
        if (Constants.OrderStatus.CANCELLED.equals(order.getStatus())) {
            log.debug("event=order.state_change.ignored orderId={} currentStatus={}", orderId, order.getStatus());
            return OrderStateTransition.noChange(order);
        }
        if (!Constants.OrderStatus.CREATED.equals(order.getStatus())) {
            throw new AppException(
                    ResponseCode.ORDER_STATUS_INVALID.getCode(),
                    "当前状态不可取消",
                    ResponseCode.ORDER_STATUS_INVALID.getCategory());
        }
        int updated = orderRepository.casUpdateStatus(orderId,
                Constants.OrderStatus.CREATED, Constants.OrderStatus.CANCELLED);
        if (updated == 1) {
            log.info("event=order.state_change.staged orderId={} from={} to={}", orderId, order.getStatus(), Constants.OrderStatus.CANCELLED);
            return OrderStateTransition.changed(orderRepository.findById(orderId));
        }
        Order latest = orderRepository.findById(orderId);
        if (Constants.OrderStatus.CANCELLED.equals(latest.getStatus())) {
            log.debug("event=order.state_change.concurrent_noop orderId={} currentStatus={}", orderId, latest.getStatus());
            return OrderStateTransition.noChange(latest);
        }
        throw new AppException(
                ResponseCode.ORDER_STATUS_INVALID.getCode(),
                "取消失败，状态已变更",
                ResponseCode.ORDER_STATUS_INVALID.getCategory());
    }

    @Override
    public OrderStateTransition handlePaymentSuccess(Long orderId) {
        Order order = getOrder(orderId);
        String status = order.getStatus();
        if (PAID_OR_AFTER.contains(status)) {
            // 已支付成功或更后：重复消息 no-op
            log.debug("event=order.state_change.ignored orderId={} currentStatus={}", orderId, order.getStatus());
            return OrderStateTransition.noChange(order);
        }
        if (Constants.OrderStatus.CANCELLED.equals(status)
                || Constants.OrderStatus.CREATE_FAILED.equals(status)) {
            // 不得恢复已取消/创建失败的订单，抛出明确异常交给支付退款/人工排查边界
            throw new AppException(
                    ResponseCode.ORDER_STATUS_INVALID.getCode(),
                    "订单已取消/创建失败，支付成功不可恢复订单",
                    ResponseCode.ORDER_STATUS_INVALID.getCategory());
        }
        if (!Constants.OrderStatus.CREATED.equals(status)) {
            throw new AppException(
                    ResponseCode.ORDER_STATUS_INVALID.getCode(),
                    "当前状态不可支付成功: " + status,
                    ResponseCode.ORDER_STATUS_INVALID.getCategory());
        }
        String target = order.isGroupBuy() ? Constants.OrderStatus.WAIT_GROUP : Constants.OrderStatus.WAIT_SHIP;
        int updated = orderRepository.casUpdateStatus(orderId, Constants.OrderStatus.CREATED, target);
        if (updated == 1) {
            log.info("event=order.state_change.staged orderId={} from={} to={}", orderId, order.getStatus(), target);
            return OrderStateTransition.changed(orderRepository.findById(orderId));
        }
        Order latest = orderRepository.findById(orderId);
        if (PAID_OR_AFTER.contains(latest.getStatus())) {
            log.debug("event=order.state_change.concurrent_noop orderId={} currentStatus={}", orderId, latest.getStatus());
            return OrderStateTransition.noChange(latest);
        }
        throw new AppException(
                ResponseCode.ORDER_STATUS_INVALID.getCode(),
                "支付成功状态推进失败，请重试: " + latest.getStatus(),
                ResponseCode.ORDER_STATUS_INVALID.getCategory());
    }

    @Override
    public OrderStateTransition handleGroupSuccessForOrder(Long orderId) {
        Order order = getOrder(orderId);
        String status = order.getStatus();
        if (WAIT_SHIP_OR_AFTER.contains(status)) {
            log.debug("event=order.state_change.ignored orderId={} currentStatus={}", orderId, order.getStatus());
            return OrderStateTransition.noChange(order);
        }
        if (Constants.OrderStatus.WAIT_GROUP.equals(status)) {
            int updated = orderRepository.casUpdateStatus(orderId,
                    Constants.OrderStatus.WAIT_GROUP, Constants.OrderStatus.WAIT_SHIP);
            if (updated == 1) {
                log.info("event=order.state_change.staged orderId={} from={} to={}", orderId, order.getStatus(), Constants.OrderStatus.WAIT_SHIP);
                return OrderStateTransition.changed(orderRepository.findById(orderId));
            }
            Order latest = orderRepository.findById(orderId);
            if (WAIT_SHIP_OR_AFTER.contains(latest.getStatus())) {
                log.debug("event=order.state_change.concurrent_noop orderId={} currentStatus={}", orderId, latest.getStatus());
                return OrderStateTransition.noChange(latest);
            }
            throw new AppException(
                    ResponseCode.ORDER_STATUS_INVALID.getCode(),
                    "成团推进失败，请重试: " + latest.getStatus(),
                    ResponseCode.ORDER_STATUS_INVALID.getCategory());
        }
        // 仍为 CREATED：PaymentSucceeded 的推进尚未完成，抛异常让 TeamSucceeded 重试，不能直接 ACK 丢失
        throw new AppException(
                ResponseCode.ORDER_STATUS_INVALID.getCode(),
                "订单尚未支付成功，成团事件稍后重试: " + status,
                ResponseCode.ORDER_STATUS_INVALID.getCategory());
    }

    @Override
    public OrderStateTransition handleTeamTimeout(Long orderId) {
        Order order = getOrder(orderId);
        String status = order.getStatus();
        if (Constants.OrderStatus.CREATED.equals(status)) {
            int updated = orderRepository.casUpdateStatus(orderId,
                    Constants.OrderStatus.CREATED, Constants.OrderStatus.CANCELLED);
            if (updated == 1) {
                log.info("event=order.state_change.staged orderId={} from={} to={}", orderId, order.getStatus(), Constants.OrderStatus.CANCELLED);
                return OrderStateTransition.changed(orderRepository.findById(orderId));
            }
            Order latest = orderRepository.findById(orderId);
            if (Constants.OrderStatus.CANCELLED.equals(latest.getStatus())) {
                log.debug("event=order.state_change.concurrent_noop orderId={} currentStatus={}", orderId, latest.getStatus());
                return OrderStateTransition.noChange(latest);
            }
            throw new AppException(
                    ResponseCode.ORDER_STATUS_INVALID.getCode(),
                    "未支付超时取消失败，请重试",
                    ResponseCode.ORDER_STATUS_INVALID.getCategory());
        }
        if (Constants.OrderStatus.WAIT_GROUP.equals(status)) {
            int updated = orderRepository.casUpdateStatus(orderId,
                    Constants.OrderStatus.WAIT_GROUP, Constants.OrderStatus.REFUNDING);
            if (updated == 1) {
                log.info("event=order.state_change.staged orderId={} from={} to={}", orderId, order.getStatus(), Constants.OrderStatus.REFUNDING);
                return OrderStateTransition.changed(orderRepository.findById(orderId));
            }
            Order latest = orderRepository.findById(orderId);
            if (PAID_OR_AFTER.contains(latest.getStatus())) {
                log.debug("event=order.state_change.concurrent_noop orderId={} currentStatus={}", orderId, latest.getStatus());
                return OrderStateTransition.noChange(latest);
            }
            throw new AppException(
                    ResponseCode.ORDER_STATUS_INVALID.getCode(),
                    "团超时退款状态推进失败，请重试: " + latest.getStatus(),
                    ResponseCode.ORDER_STATUS_INVALID.getCategory());
        }
        // 其他状态（已取消/已发货等）：无副作用，no-op
        log.debug("event=order.state_change.ignored orderId={} currentStatus={}", orderId, order.getStatus());
        return OrderStateTransition.noChange(order);
    }

    @Override
    public OrderStateTransition markShipped(Long orderId) {
        return forward(orderId, statusSet(Constants.OrderStatus.WAIT_SHIP),
                Constants.OrderStatus.SHIPPED, SHIPPED_OR_AFTER);
    }

    @Override
    public OrderStateTransition markArrived(Long orderId) {
        // 抗乱序：WAIT_SHIP 或 SHIPPED 均可推进到 ARRIVED，后到 Shipped 不倒退
        return forward(orderId,
                statusSet(Constants.OrderStatus.WAIT_SHIP, Constants.OrderStatus.SHIPPED),
                Constants.OrderStatus.ARRIVED, ARRIVED_OR_AFTER);
    }

    @Override
    public OrderStateTransition markReceived(Long orderId) {
        return forward(orderId, statusSet(Constants.OrderStatus.ARRIVED),
                Constants.OrderStatus.RECEIVED, RECEIVED_OR_AFTER);
    }

    @Override
    public OrderStateTransition markRefundApplying(Long orderId) {
        return forward(orderId, statusSet(Constants.OrderStatus.RECEIVED),
                Constants.OrderStatus.REFUND_APPLYING, REFUND_APPLYING_OR_AFTER);
    }

    @Override
    public OrderStateTransition markRefunding(Long orderId) {
        return forward(orderId,
                statusSet(Constants.OrderStatus.RECEIVED, Constants.OrderStatus.REFUND_APPLYING),
                Constants.OrderStatus.REFUNDING, REFUNDING_OR_AFTER);
    }

    @Override
    public OrderStateTransition markRefundRejected(Long orderId) {
        return forward(orderId,
                statusSet(Constants.OrderStatus.RECEIVED, Constants.OrderStatus.REFUND_APPLYING),
                Constants.OrderStatus.REFUND_REJECTED, REFUND_REJECTED_OR_AFTER);
    }

    @Override
    public OrderStateTransition markRefunded(Long orderId) {
        return forward(orderId,
                statusSet(Constants.OrderStatus.RECEIVED, Constants.OrderStatus.REFUND_APPLYING,
                        Constants.OrderStatus.REFUNDING),
                Constants.OrderStatus.REFUNDED, REFUNDED_OR_AFTER);
    }

    /**
     * 通用单调投影：CAS 成功返回 changed=true；已处于 noOp 状态（目标或更后/终态）返回 no-op；
     * 前置状态未就绪或 CAS 竞争失败（重读后仍未推进）抛异常交给 MQ 重试。
     */
    private OrderStateTransition forward(Long orderId, Set<String> fromStatuses,
                                          String toStatus, Set<String> noOpStatuses) {
        Order order = getOrder(orderId);
        if (noOpStatuses.contains(order.getStatus())) {
            log.debug("event=order.state_change.ignored orderId={} currentStatus={}", orderId, order.getStatus());
            return OrderStateTransition.noChange(order);
        }
        if (!fromStatuses.contains(order.getStatus())) {
            log.warn("event=order.state_change.not_ready orderId={} currentStatus={} targetStatus={}",
                    orderId, order.getStatus(), toStatus);
            throw new AppException(
                    ResponseCode.ORDER_STATUS_INVALID.getCode(),
                    "状态不可推进: " + order.getStatus(),
                    ResponseCode.ORDER_STATUS_INVALID.getCategory());
        }
        int updated = orderRepository.casUpdateStatusIn(orderId, fromStatuses, toStatus);
        if (updated == 1) {
            log.info("event=order.state_change.staged orderId={} from={} to={}", orderId, order.getStatus(), toStatus);
            return OrderStateTransition.changed(orderRepository.findById(orderId));
        }
        Order latest = orderRepository.findById(orderId);
        if (noOpStatuses.contains(latest.getStatus()) || toStatus.equals(latest.getStatus())) {
            log.debug("event=order.state_change.concurrent_noop orderId={} currentStatus={}", orderId, latest.getStatus());
            return OrderStateTransition.noChange(latest);
        }
        throw new AppException(
                ResponseCode.ORDER_STATUS_INVALID.getCode(),
                "状态迁移 CAS 竞争失败，请重试: " + latest.getStatus(),
                ResponseCode.ORDER_STATUS_INVALID.getCategory());
    }

    private static Set<String> statusSet(String... statuses) {
        return new HashSet<>(Arrays.asList(statuses));
    }
}
