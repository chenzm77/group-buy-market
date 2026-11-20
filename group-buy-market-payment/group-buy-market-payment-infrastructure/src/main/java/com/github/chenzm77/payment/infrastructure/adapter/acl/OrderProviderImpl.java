package com.github.chenzm77.payment.infrastructure.adapter.acl;

import com.github.chenzm77.order.api.v1_0_0.IOrderService;
import com.github.chenzm77.order.api.v1_0_0.dto.OrderDTO;
import com.github.chenzm77.order.api.v1_0_0.dto.QueryOrderRequestDTO;
import com.github.chenzm77.payment.domain.acl.OrderProvider;
import org.apache.dubbo.config.annotation.DubboReference;
import org.apache.dubbo.rpc.RpcContext;
import org.springframework.stereotype.Component;

@Component
public class OrderProviderImpl implements OrderProvider {

    @DubboReference(version = IOrderService.VERSION, check = false)
    private IOrderService orderService;

    @Override
    public OrderInfo getOrderInfo(Long orderId) {
        String userId = RpcContext.getServerAttachment().getAttachment("x-gbm-user-id");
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
                .status(data.getStatus())
                .build();
    }
}
