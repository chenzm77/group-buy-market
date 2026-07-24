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

    @Resource private OrderRepository orderRepository;
    @Resource private NormalOrderPlaceStrategy normalStrategy;
    @Resource private GroupBuyOrderPlaceStrategy groupBuyStrategy;
    private Map<String, OrderPlaceStrategy> strategyMap;

    @PostConstruct
    public void init() {
        strategyMap = new HashMap<>();
        strategyMap.put(normalStrategy.orderType(), normalStrategy);
        strategyMap.put(groupBuyStrategy.orderType(), groupBuyStrategy);
    }

    @Override
    public Order placeOrder(OrderPlaceContext ctx) {
        // 幂等
        Order existing = orderRepository.findByRequestId(ctx.getRequestId());
        if (existing != null)
            return existing;

        // 选策略
        OrderPlaceStrategy strategy = strategyMap.get(ctx.getOrderType());
        if (strategy == null)
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "未知订单类型");

        // 前置校验（商品/库存/价格）
        strategy.preValidate(ctx);

        // 预留资源
        ReserveResult reserve = strategy.reserveResource(ctx);

        // 创建订单
        Order order = Order.create(ctx.getRequestId(), ctx.getUserId(), ctx.getOrderType(),
                ctx.getSpuId(), ctx.getSkuId(), ctx.getActivityId(),
                reserve.getTeamId(), reserve.getTeamMemberId(),
                ctx.getQuantity(), ctx.getAmount(), ctx.getAddressId());
        orderRepository.save(order);

        // 后置处理（回写库存/bindOrder）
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
    public Order cancelOrder(Long orderId, Long userId) {
        Order order = getOrder(orderId);
        if (!order.getUserId().equals(userId))
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "无权操作");
        if (!order.isCreated())
            throw new AppException(ResponseCode.ORDER_STATUS_INVALID.getCode(), "仅待支付订单可取消");

        int updated = orderRepository.casUpdateStatus(orderId, Constants.OrderStatus.CREATED, Constants.OrderStatus.CANCELLED);
        if (updated != 1)
            throw new AppException(ResponseCode.ORDER_STATUS_INVALID.getCode(), "取消失败，状态已变更");
        order.setStatus(Constants.OrderStatus.CANCELLED);
        return order;
    }

    @Override
    public Order handlePaymentSuccess(Long orderId) {
        Order order = getOrder(orderId);
        order.markPaid();
        orderRepository.casUpdateStatus(orderId, Constants.OrderStatus.CREATED, order.getStatus());
        return orderRepository.findById(orderId);
    }

    @Override
    public void handleGroupSuccessForOrder(Long orderId) {
        Order order = getOrder(orderId);
        order.markGroupSuccess();
        orderRepository.casUpdateStatus(orderId, Constants.OrderStatus.WAIT_GROUP, Constants.OrderStatus.WAIT_SHIP);
    }

    @Override
    public String handleTeamTimeout(Long orderId) {
        Order order = getOrder(orderId);
        if (order.isCreated()) {
            orderRepository.casUpdateStatus(orderId, Constants.OrderStatus.CREATED, Constants.OrderStatus.CANCELLED);
            return Constants.OrderStatus.CANCELLED;
        } else if (order.isWaitGroup()) {
            orderRepository.casUpdateStatus(orderId, Constants.OrderStatus.WAIT_GROUP, Constants.OrderStatus.REFUNDING);
            return Constants.OrderStatus.REFUNDING;
        }
        return order.getStatus(); // 已成团/已发货等，不再处理
    }

    @Override public void markShipped(Long orderId) {
        cas(orderId, Constants.OrderStatus.WAIT_SHIP, Constants.OrderStatus.SHIPPED);
    }
    @Override public void markReceived(Long orderId) {
        cas(orderId, Constants.OrderStatus.SHIPPED, Constants.OrderStatus.RECEIVED);
    }
    @Override public void markRefundApplying(Long orderId) {
        cas(orderId, null, Constants.OrderStatus.REFUND_APPLYING);
    }
    @Override public void markRefunding(Long orderId) {
        cas(orderId, null, Constants.OrderStatus.REFUNDING);
    }
    @Override public void markRefunded(Long orderId) {
        cas(orderId, null, Constants.OrderStatus.REFUNDED);
    }

    private void cas(Long orderId, String from, String to) {
        if (from != null) {
            orderRepository.casUpdateStatus(orderId, from, to);
        } else {
            Order order = getOrder(orderId);
            orderRepository.casUpdateStatus(orderId, order.getStatus(), to);
        }
    }
}
