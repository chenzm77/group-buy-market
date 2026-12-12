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
import com.github.chenzm77.order.api.dto.GroupPaymentReviewDTO;
import com.github.chenzm77.order.api.dto.OrderDTO;
import com.github.chenzm77.order.api.dto.ListOrdersRequestDTO;
import com.github.chenzm77.order.api.dto.RefundOrderSnapshotDTO;
import com.github.chenzm77.order.api.dto.QueryOrderRequestDTO;
import com.github.chenzm77.order.api.dto.ListFailedSystemRefundsRequestDTO;
import com.github.chenzm77.order.api.dto.RetrySystemRefundCommandDTO;
import com.github.chenzm77.order.api.dto.SystemRefundDTO;
import java.util.List;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.trigger.context.RpcUserContext;
import com.github.chenzm77.order.trigger.observability.OrderCreationMetrics;
import com.github.chenzm77.order.types.enums.ResponseCode;
import jakarta.annotation.Resource;
import org.apache.dubbo.config.annotation.DubboService;
import com.github.chenzm77.order.trigger.Application;

@DubboService(version = Application.SERVICE_VERSION)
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
            return orderApplicationService.createOrder(request, userId);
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
        return orderApplicationService.queryOrder(request, rpcUserContext.getUserIdRequired());
    }

    @Override
    public List<SystemRefundDTO> listFailedSystemRefunds(ListFailedSystemRefundsRequestDTO request) {
        rpcUserContext.requireAdmin();
        return orderApplicationService.listFailedSystemRefunds(request);
    }

    @Override
    public void retrySystemRefund(RetrySystemRefundCommandDTO request) {
        rpcUserContext.requireAdmin();
        orderApplicationService.retrySystemRefund(request);
    }

    @Override
    public RefundOrderSnapshotDTO queryRefundOrder(Long orderId) {
        return orderApplicationService.queryRefundOrder(orderId, rpcUserContext.getUserIdRequired());
    }

    @Override
    public void cancelOrder(CancelOrderCommandDTO request) {
        orderApplicationService.cancelOrder(request, rpcUserContext.getUserIdRequired());
    }

    @Override
    public GroupPaymentReviewDTO reconcileGroupMemberPayment(Long orderId, Long teamId) {
        return orderApplicationService.reconcileGroupMemberPayment(orderId, teamId);
    }

    @Override
    public OrderCreationDecisionDTO queryOrderCreationDecision(Long orderId) {
        // M6：接入 OrderCreationProcessRepository 真实查询；当前返回 found=false（不改变租约）
        return orderApplicationService.queryOrderCreationDecision(orderId);
    }

    @Override
    public List<OrderDTO> listOrders(ListOrdersRequestDTO request) {
        return orderApplicationService.listOrders(request, rpcUserContext.getUserIdRequired());
    }
}
