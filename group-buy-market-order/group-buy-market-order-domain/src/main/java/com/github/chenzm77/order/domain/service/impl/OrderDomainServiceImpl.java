package com.github.chenzm77.order.domain.service.impl;

import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.order.repository.OrderRepository;
import com.github.chenzm77.order.domain.service.OrderDomainService;
import com.github.chenzm77.order.domain.strategy.OrderPlaceContext;
import com.github.chenzm77.order.domain.strategy.OrderPlaceStrategy;
import com.github.chenzm77.order.domain.strategy.ReserveResult;
import com.github.chenzm77.order.domain.strategy.impl.GroupBuyOrderPlaceStrategy;
import com.github.chenzm77.order.domain.strategy.impl.NormalOrderPlaceStrategy;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.order.types.exception.AppException;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import javax.annotation.Resource;
import java.util.HashMap;
import java.util.Map;

@Service
public class OrderDomainServiceImpl implements OrderDomainService {

    @Resource
    private OrderRepository orderRepository;
    @Resource
    private NormalOrderPlaceStrategy normalStrategy;
    @Resource
    private GroupBuyOrderPlaceStrategy groupBuyStrategy;
    private Map<String, OrderPlaceStrategy> strategyMap;

    @PostConstruct
    public void init() {
        strategyMap = new HashMap<>();
        strategyMap.put(normalStrategy.orderType(), normalStrategy);
        strategyMap.put(groupBuyStrategy.orderType(), groupBuyStrategy);
    }

    @Override
    public Order placeOrder(OrderPlaceContext ctx) {
        // 1. 幂等
        Order existing = orderRepository.findByRequestId(ctx.getRequestId());
        if (existing != null)
            return existing;

        // 2. 选策略
        OrderPlaceStrategy strategy = strategyMap.get(ctx.getOrderType());
        if (strategy == null)
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "未知订单类型");

        // 3. 校验
        strategy.preValidate(ctx);

        // 4. 预留资源（锁库存/占团位）
        ReserveResult reserve = strategy.reserveResource(ctx);

        // 5. 创建订单
        Order order = Order.create(ctx.getRequestId(), ctx.getUserId(), ctx.getOrderType(),
                ctx.getSpuId(), ctx.getSkuId(), ctx.getActivityId(),
                reserve.getTeamId(), reserve.getTeamMemberId(),
                ctx.getQuantity(), ctx.getAmount(), ctx.getAddressId());
        orderRepository.save(order);

        // 6. 后置处理（回写库存/绑定团）
        strategy.afterOrderCreated(order, ctx);

        return order;
    }

    @Override
    public Order getOrder(Long orderId) {
        Order order = orderRepository.findById(orderId);
        if (order == null)
            throw new AppException(ResponseCode.ORDER_NOT_FOUND.getCode(), ResponseCode.ORDER_NOT_FOUND.getInfo());
        return order;
    }

    @Override
    public void cancelOrder(Long orderId, Long userId) {
        Order order = getOrder(orderId);
        if (!order.getUserId().equals(userId))
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "无权操作");
        order.cancel();
        int updated = orderRepository.casUpdateStatus(orderId, Constants.OrderStatus.CREATED, Constants.OrderStatus.CANCELLED);
        if (updated != 1)
            throw new AppException(ResponseCode.ORDER_STATUS_INVALID.getCode(), "取消失败，状态已变更");

        // 释放资源
        if (order.isGroupBuy())
            groupBuyStrategy.releaseResource(order);
    }

    @Override
    public Order handlePaymentSuccess(Long orderId) {
        Order order = getOrder(orderId);
        order.markPaid();
        orderRepository.casUpdateStatus(orderId, Constants.OrderStatus.CREATED, order.getStatus());
        return orderRepository.findById(orderId);
    }

    @Override
    public Order handleGroupSuccess(Long teamId) {
        // 查 team 下的订单… 但这需要 team 信息。外层由 app 层拿 teamId 查成员再调。
        // 这里暂时收 orderId，实际在 app 层拿到拼团服务的成员 orderId 列表逐个调用
        throw new UnsupportedOperationException("由 app 层逐个 orderId 调用 markGroupSuccess(Long orderId) 方法");
    }

    public void markGroupSuccessForOrder(Long orderId) {
        Order order = getOrder(orderId);
        order.markGroupSuccess();
        orderRepository.casUpdateStatus(orderId, Constants.OrderStatus.WAIT_GROUP, Constants.OrderStatus.WAIT_SHIP);
    }

    @Override
    public void handleTeamTimeout(Long orderId) {
        Order order = getOrder(orderId);
        if (order.isCreated()) { // CREATED：关单
            int updated = orderRepository.casUpdateStatus(orderId, Constants.OrderStatus.CREATED, Constants.OrderStatus.CANCELLED);
            if (updated == 1 && order.isGroupBuy()) groupBuyStrategy.releaseResource(order);
        } else if (order.isWaitGroup()) { // WAIT_GROUP：退款
            order.timeoutRefund();
            orderRepository.casUpdateStatus(orderId, Constants.OrderStatus.WAIT_GROUP, Constants.OrderStatus.REFUNDING);
            // 发退款命令由 app 层处理
        }
    }

    @Override public void markShipped(Long orderId) {
        Order order = getOrder(orderId); order.markShipped();
        orderRepository.casUpdateStatus(orderId, Constants.OrderStatus.WAIT_SHIP, Constants.OrderStatus.SHIPPED);
    }

    @Override public void markReceived(Long orderId) {
        Order order = getOrder(orderId); order.markReceived();
        orderRepository.casUpdateStatus(orderId, Constants.OrderStatus.SHIPPED, Constants.OrderStatus.RECEIVED);
    }
    @Override public void markRefundApplying(Long orderId) {
        Order order = getOrder(orderId); order.markRefundApplying();
        orderRepository.casUpdateStatus(orderId, order.getStatus(), Constants.OrderStatus.REFUND_APPLYING);
    }
    @Override public void markRefunding(Long orderId) {
        Order order = getOrder(orderId); order.markRefunding();
        orderRepository.casUpdateStatus(orderId, order.getStatus(), Constants.OrderStatus.REFUNDING);
    }
    @Override public void markRefunded(Long orderId) {
        Order order = getOrder(orderId); order.markRefunded();
        orderRepository.casUpdateStatus(orderId, order.getStatus(), Constants.OrderStatus.REFUNDED);
    }
}
