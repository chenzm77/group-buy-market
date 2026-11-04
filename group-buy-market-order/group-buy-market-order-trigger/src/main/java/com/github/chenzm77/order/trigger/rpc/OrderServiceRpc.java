package com.github.chenzm77.order.trigger.rpc;

import com.alibaba.csp.sentinel.Entry;
import com.alibaba.csp.sentinel.EntryType;
import com.alibaba.csp.sentinel.SphU;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.order.api.IOrderService;
import com.github.chenzm77.order.api.dto.CancelOrderCommandDTO;
import com.github.chenzm77.order.api.dto.CreateOrderCommandDTO;
import com.github.chenzm77.order.api.dto.CreateOrderResponseDTO;
import com.github.chenzm77.order.api.dto.OrderCreationDecisionDTO;
import com.github.chenzm77.order.api.dto.OrderDTO;
import com.github.chenzm77.order.api.dto.QueryOrderRequestDTO;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.trigger.context.RpcUserContext;
import com.github.chenzm77.order.trigger.observability.OrderCreationMetrics;
import com.github.chenzm77.order.types.enums.ResponseCode;
import jakarta.annotation.Resource;
import org.apache.dubbo.config.annotation.DubboService;

@DubboService(version = "1.0.0")
public class OrderServiceRpc implements IOrderService {

    public static final String CREATE_ORDER_RESOURCE = "order.createOrder";

    @Resource
    private OrderApplicationService orderApplicationService;

    @Resource
    private RpcUserContext rpcUserContext;

    @Resource
    private OrderCreationMetrics orderCreationMetrics;

    @Override
    public CreateOrderResponseDTO createOrder(CreateOrderCommandDTO request) {
        long startNanos = System.nanoTime();
        orderCreationMetrics.requestStarted();
        Entry entry = null;
        try {
            Long userId = rpcUserContext.getUserIdRequired();
            // 在进入 TCC 前做准入判断；拒绝不会创建流程记录，也不会预占任何资源。
            entry = SphU.entry(CREATE_ORDER_RESOURCE, EntryType.IN);
            return OrderRpcAssembler.toCreateResponse(orderApplicationService.createOrder(OrderRpcAssembler.toCreateCommand(request), userId));
        } catch (BlockException e) {
            throw new AppException(
                    ResponseCode.ORDER_CREATION_RATE_LIMITED.getCode(),
                    ResponseCode.ORDER_CREATION_RATE_LIMITED.getInfo(),
                    ResponseCode.ORDER_CREATION_RATE_LIMITED.getCategory());
        } finally {
            try {
                if (entry != null)
                    entry.exit();
            } finally {
                // 所有退出路径都收尾，包括未登录、被限流和业务异常；不改变原有异常传播。
                orderCreationMetrics.requestFinished((System.nanoTime() - startNanos) / 1_000_000_000.0);
            }
        }
    }

    @Override
    public OrderDTO queryOrder(QueryOrderRequestDTO request) {
        return OrderRpcAssembler.toOrderDTOWithItems(
                orderApplicationService.queryOrder(request.getOrderId(), rpcUserContext.getUserIdRequired()));
    }

    @Override
    public void cancelOrder(CancelOrderCommandDTO request) {
        orderApplicationService.cancelOrder(request.getOrderId(), rpcUserContext.getUserIdRequired());
    }

    @Override
    public OrderCreationDecisionDTO queryOrderCreationDecision(Long orderId) {
        // 只读创建决策；未找到流程时由 RPC 适配器返回 found=false，不改变租约。
        return OrderRpcAssembler.toDecision(orderId, orderApplicationService.queryOrderCreationDecision(orderId));
    }
}
