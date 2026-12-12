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
            Constants.OrderStatus.RECEIVED,
            Constants.OrderStatus.CLOSED);
    private static final Set<String> WAIT_SHIP_OR_AFTER = statusSet(
            Constants.OrderStatus.WAIT_SHIP, Constants.OrderStatus.SHIPPED,
            Constants.OrderStatus.ARRIVED, Constants.OrderStatus.RECEIVED,
            Constants.OrderStatus.CANCELLED, Constants.OrderStatus.CREATE_FAILED,
            Constants.OrderStatus.CLOSED);
    private static final Set<String> SHIPPED_OR_AFTER = statusSet(
            Constants.OrderStatus.SHIPPED, Constants.OrderStatus.ARRIVED,
            Constants.OrderStatus.RECEIVED,
            Constants.OrderStatus.CANCELLED,
            Constants.OrderStatus.CREATE_FAILED, Constants.OrderStatus.CLOSED);
    private static final Set<String> ARRIVED_OR_AFTER = statusSet(
            Constants.OrderStatus.ARRIVED, Constants.OrderStatus.RECEIVED,
            Constants.OrderStatus.CANCELLED, Constants.OrderStatus.CREATE_FAILED,
            Constants.OrderStatus.CLOSED);
    private static final Set<String> RECEIVED_OR_AFTER = statusSet(
            Constants.OrderStatus.RECEIVED,
            Constants.OrderStatus.CANCELLED,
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
        Order order = getOrderForUpdate(orderId);
        order.assertOwner(userId);
        if (Constants.OrderStatus.CANCELLED.equals(order.getStatus())) {
            log.debug("event=order.state_change.ignored orderId={} currentStatus={}", orderId, order.getStatus());
            return OrderStateTransition.noChange(order);
        }
        order.cancelByUser();
        return saveTransition(order, Constants.OrderStatus.CREATED);
    }

    @Override
    public OrderStateTransition handlePaymentSuccess(Order order) {
        if (PAID_OR_AFTER.contains(order.getStatus())) return OrderStateTransition.noChange(order);
        order.paySuccess();
        return saveTransition(order, Constants.OrderStatus.CREATED);
    }

    @Override
    public OrderStateTransition handleGroupSuccessForOrder(Long orderId, Long teamId) {
        Order order = getOrderForUpdate(orderId);
        if (!order.isGroupBuy() || teamId == null || !teamId.equals(order.getTeamId())) {
            throw new IllegalArgumentException("成团事件与订单所属团不匹配 orderId=" + orderId);
        }
        if (WAIT_SHIP_OR_AFTER.contains(order.getStatus())) return OrderStateTransition.noChange(order);
        order.groupSuccess();
        return saveTransition(order, Constants.OrderStatus.WAIT_GROUP);
    }

    @Override
    public OrderStateTransition handleTeamTimeout(Order order) {
        String previous = order.getStatus();
        order.timeoutByGroupFailed();
        if (previous.equals(order.getStatus())) return OrderStateTransition.noChange(order);
        return saveTransition(order, previous);
    }

    /** 复用本事务已锁定的聚合，只有成功变更状态才允许应用层发消息。 */
    private OrderStateTransition saveTransition(Order order, String previous) {
        if (orderRepository.casUpdateStatus(order.getId(), previous, order.getStatus()) != 1) {
            throw new IllegalStateException("订单状态更新冲突 orderId=" + order.getId());
        }
        return OrderStateTransition.changed(order);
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
        return forward(orderId, statusSet(Constants.OrderStatus.WAIT_SHIP, Constants.OrderStatus.SHIPPED, Constants.OrderStatus.ARRIVED),
                Constants.OrderStatus.RECEIVED, RECEIVED_OR_AFTER);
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
            order.setStatus(toStatus);
            return OrderStateTransition.changed(order);
        }
        // 条件更新未命中时用当前读核实并发推进结果，避免重复读到事务旧快照。
        Order latest = getOrderForUpdate(orderId);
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
