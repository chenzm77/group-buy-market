package com.github.chenzm77.payment.infrastructure.adapter.acl;

import com.github.chenzm77.order.api.IOrderService;
import com.github.chenzm77.order.api.dto.OrderDTO;
import com.github.chenzm77.order.api.dto.QueryOrderRequestDTO;
import com.github.chenzm77.payment.domain.acl.OrderProvider;
import org.apache.dubbo.rpc.RpcContext;

import java.util.function.Supplier;

public class OrderProviderImpl implements OrderProvider {

    private final Supplier<IOrderService> selectedOrderService;

    public OrderProviderImpl(Supplier<IOrderService> selectedOrderService) {
        this.selectedOrderService = selectedOrderService;
    }

    @Override
    public OrderInfo getOrderInfo(Long orderId) {
        String userId = RpcContext.getServerAttachment().getAttachment("x-gbm-user-id");
        IOrderService orderService = selectedOrderService.get();
        String previous = RpcContext.getClientAttachment().getAttachment("x-gbm-user-id");
        OrderDTO data;
        try {
            if (userId != null) {
                RpcContext.getClientAttachment().setAttachment("x-gbm-user-id", userId);
            }
            data = orderService.queryOrder(QueryOrderRequestDTO.builder().orderId(orderId).build());
        } finally {
            if (previous == null) {
                RpcContext.getClientAttachment().removeAttachment("x-gbm-user-id");
            } else {
                RpcContext.getClientAttachment().setAttachment("x-gbm-user-id", previous);
            }
        }
        return OrderInfo.builder()
                .orderId(data.getOrderId())
                .userId(data.getUserId())
                .orderType(data.getOrderType())
                .skuId(data.getSkuId())
                .amount(data.getAmount())
                .payableAmount(data.getPayableAmount())
                .status(data.getStatus()).paymentDeadlineAt(data.getPaymentDeadlineAt())
                .build();
    }
}
