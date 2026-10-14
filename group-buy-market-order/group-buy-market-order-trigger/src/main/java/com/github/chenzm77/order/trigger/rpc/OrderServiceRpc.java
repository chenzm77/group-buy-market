package com.github.chenzm77.order.trigger.rpc;

import com.alibaba.csp.sentinel.Entry;
import com.alibaba.csp.sentinel.EntryType;
import com.alibaba.csp.sentinel.SphU;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.github.chenzm77.order.api.IOrderService;
import com.github.chenzm77.order.api.dto.CancelOrderCommandDTO;
import com.github.chenzm77.order.api.dto.CreateOrderCommandDTO;
import com.github.chenzm77.order.api.dto.CreateOrderResponseDTO;
import com.github.chenzm77.order.api.dto.OrderCreationDecisionDTO;
import com.github.chenzm77.order.api.dto.OrderDTO;
import com.github.chenzm77.order.api.dto.QueryOrderRequestDTO;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.trigger.context.RpcUserContext;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import org.apache.dubbo.config.annotation.DubboService;

import jakarta.annotation.Resource;

@DubboService(version = "1.0.0")
public class OrderServiceRpc implements IOrderService {

    public static final String CREATE_ORDER_RESOURCE = "order.createOrder";

    @Resource
    private OrderApplicationService orderApplicationService;

    @Resource
    private RpcUserContext rpcUserContext;

    @Override
    public CreateOrderResponseDTO createOrder(CreateOrderCommandDTO request) {
        Long userId = rpcUserContext.getUserIdRequired();
        Entry entry = null;
        try {
            // 在进入 TCC 前做准入判断；拒绝不会创建流程记录，也不会预占任何资源。
            entry = SphU.entry(CREATE_ORDER_RESOURCE, EntryType.IN);
            return orderApplicationService.createOrder(request, userId);
        } catch (BlockException e) {
            throw new AppException(
                    ResponseCode.ORDER_CREATION_RATE_LIMITED.getCode(),
                    ResponseCode.ORDER_CREATION_RATE_LIMITED.getInfo(),
                    ResponseCode.ORDER_CREATION_RATE_LIMITED.getCategory());
        } finally {
            if (entry != null) entry.exit();
        }
    }

    @Override
    public OrderDTO queryOrder(QueryOrderRequestDTO request) {
        return orderApplicationService.queryOrder(request.getOrderId(), rpcUserContext.getUserIdRequired());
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
