package com.github.chenzm77.order.trigger.rpc;

import com.github.chenzm77.order.api.IOrderService;
import com.github.chenzm77.order.api.dto.*;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import org.apache.dubbo.config.annotation.DubboService;

import javax.annotation.Resource;

@DubboService(version = "1.0.0")
public class OrderServiceRpc implements IOrderService {

    @Resource
    private OrderApplicationService orderApplicationService;

    @Override
    public CreateOrderResponseDTO createOrder(CreateOrderCommandDTO request) {
        return orderApplicationService.createOrder(request);
    }

    @Override
    public OrderDTO queryOrder(QueryOrderRequestDTO request) {
        return orderApplicationService.queryOrder(request);
    }

    @Override
    public void cancelOrder(CancelOrderCommandDTO request) {
        orderApplicationService.cancelOrder(request);
    }
}
