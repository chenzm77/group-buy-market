package com.github.chenzm77.order.trigger.rpc;

import com.github.chenzm77.order.api.IOrderService;
import com.github.chenzm77.order.api.dto.CancelOrderCommandDTO;
import com.github.chenzm77.order.api.dto.CreateOrderCommandDTO;
import com.github.chenzm77.order.api.dto.CreateOrderResponseDTO;
import com.github.chenzm77.order.api.dto.OrderCreationDecisionDTO;
import com.github.chenzm77.order.api.dto.OrderDTO;
import com.github.chenzm77.order.api.dto.QueryOrderRequestDTO;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.trigger.context.RpcUserContext;
import org.apache.dubbo.config.annotation.DubboService;

import jakarta.annotation.Resource;

@DubboService(version = "1.0.0")
public class OrderServiceRpc implements IOrderService {

    @Resource
    private OrderApplicationService orderApplicationService;

    @Resource
    private RpcUserContext rpcUserContext;

    @Override
    public CreateOrderResponseDTO createOrder(CreateOrderCommandDTO request) {
        return orderApplicationService.createOrder(request, rpcUserContext.getUserIdRequired());
    }

    @Override
    public OrderDTO queryOrder(QueryOrderRequestDTO request) {
        return orderApplicationService.queryOrder(request.getOrderId());
    }

    @Override
    public void cancelOrder(CancelOrderCommandDTO request) {
        orderApplicationService.cancelOrder(request.getOrderId(), rpcUserContext.getUserIdRequired());
    }

    @Override
    public OrderCreationDecisionDTO queryOrderCreationDecision(Long orderId) {
        // M6：接入 OrderCreationProcessRepository 真实查询；当前返回 found=false（不改变租约）
        return orderApplicationService.queryOrderCreationDecision(orderId);
    }
}