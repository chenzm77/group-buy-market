package com.github.chenzm77.order.api.v1_0_0;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.common.gateway.GatewayApi;
import com.github.chenzm77.common.gateway.GatewayPlugin;
import com.github.chenzm77.common.gateway.GatewayAccess;
import com.github.chenzm77.common.gateway.GatewayHttpMethod;

import com.github.chenzm77.order.api.v1_0_0.dto.*;

/** Order RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IOrderService {

    String VERSION = "1.0.0";

    @GatewayApi(path = "/api/orders/create",
            method = GatewayHttpMethod.POST,
            access = GatewayAccess.LOGIN,
            beforeInvoke = {@GatewayPlugin(name = "rate-limit.v1", config = "{\"name\":\"order-create\",\"subject\":\"user\",\"algorithm\":\"sliding-window\",\"windowMs\":10000,\"limit\":3}")})
    CreateOrderResponseDTO createOrder(CreateOrderCommandDTO request) throws AppException;

    @GatewayApi(path = "/api/orders/detail", method = GatewayHttpMethod.GET, access = GatewayAccess.LOGIN)
    OrderDTO queryOrder(QueryOrderRequestDTO request) throws AppException;

    @GatewayApi(path = "/api/orders/cancel", method = GatewayHttpMethod.POST, access = GatewayAccess.LOGIN)
    void cancelOrder(CancelOrderCommandDTO request) throws AppException;

    /** 创建决策只读查询（供三参与者对账；不改变租约，无需用户上下文） */
    OrderCreationDecisionDTO queryOrderCreationDecision(Long orderId) throws AppException;
}
