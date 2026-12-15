package com.github.chenzm77.order.api;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.common.gateway.GatewayApi;
import com.github.chenzm77.common.gateway.GatewayPlugin;
import com.github.chenzm77.common.gateway.GatewayAccess;
import com.github.chenzm77.common.gateway.GatewayHttpMethod;

import com.github.chenzm77.order.api.dto.*;

/** Order RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IOrderService {

    @GatewayApi(path = "/api/orders/create",
            timeoutMs = 10_000, // 报价、地址查询、并行 Try（单次 3s，可重试一次）和本地提交
            method = GatewayHttpMethod.POST,
            access = GatewayAccess.LOGIN,
            beforeInvoke = {@GatewayPlugin(name = "rate-limit.v1", config = "{\"name\":\"order-create\",\"subject\":\"user\",\"algorithm\":\"sliding-window\",\"windowMs\":10000,\"limit\":3}")})
    CreateOrderResponseDTO createOrder(CreateOrderCommandDTO request) throws AppException;

    @GatewayApi(path = "/api/orders/detail", method = GatewayHttpMethod.GET, access = GatewayAccess.LOGIN)
    OrderDTO queryOrder(QueryOrderRequestDTO request) throws AppException;

    @GatewayApi(path = "/api/orders/cancel", method = GatewayHttpMethod.POST, access = GatewayAccess.LOGIN)
    void cancelOrder(CancelOrderCommandDTO request) throws AppException;

    @GatewayApi(path = "/api/admin/orders/system-refunds/failed", method = GatewayHttpMethod.GET, access = GatewayAccess.ADMIN)
    java.util.List<SystemRefundDTO> listFailedSystemRefunds(ListFailedSystemRefundsRequestDTO request) throws AppException;

    @GatewayApi(path = "/api/admin/orders/system-refunds/retry", method = GatewayHttpMethod.POST, access = GatewayAccess.ADMIN)
    void retrySystemRefund(RetrySystemRefundCommandDTO request) throws AppException;

    /** 售后内部读取，仍校验调用者所属订单。 */
    RefundOrderSnapshotDTO queryRefundOrder(Long orderId) throws AppException;

    /** 关团前核对尚未收到付款消息的成员，供 GroupBuy 内部调用。 */
    GroupPaymentReviewDTO reconcileGroupMemberPayment(Long orderId, Long teamId) throws AppException;

    /** 创建决策只读查询（供三参与者对账；不改变租约，无需用户上下文） */
    OrderCreationDecisionDTO queryOrderCreationDecision(Long orderId) throws AppException;

    @GatewayApi(path = "/api/orders/list", method = GatewayHttpMethod.GET, access = GatewayAccess.LOGIN)
    java.util.List<OrderDTO> listOrders(ListOrdersRequestDTO request) throws AppException;
}
