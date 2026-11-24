package com.github.chenzm77.refund.infrastructure.adapter.acl;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.order.api.IOrderService;
import com.github.chenzm77.order.api.dto.OrderDTO;
import com.github.chenzm77.order.api.dto.QueryOrderRequestDTO;
import com.github.chenzm77.refund.domain.acl.OrderProvider;
import com.github.chenzm77.refund.types.enums.ResponseCode;
import org.apache.dubbo.rpc.RpcContext;

import java.util.function.Supplier;

public class OrderProviderImpl implements OrderProvider {
    private final Supplier<IOrderService> selectedOrderService;

    public OrderProviderImpl(Supplier<IOrderService> selectedOrderService) {
        this.selectedOrderService = selectedOrderService;
    }

    @Override
    public void assertOrderOwner(Long orderId, Long userId) {
        if (userId == null) {
            throw denied();
        }
        // 只转发服务已确认的身份，不从请求体读取；调用后恢复原有客户端上下文。
        IOrderService orderService = selectedOrderService.get();
        String previous = RpcContext.getClientAttachment().getAttachment("x-gbm-user-id");
        try {
            RpcContext.getClientAttachment().setAttachment("x-gbm-user-id", userId.toString());
            OrderDTO order = orderService.queryOrder(QueryOrderRequestDTO.builder().orderId(orderId).build());
            if (order == null || !userId.equals(order.getUserId())) {
                throw denied();
            }
        } finally {
            if (previous == null) {
                RpcContext.getClientAttachment().removeAttachment("x-gbm-user-id");
            } else {
                RpcContext.getClientAttachment().setAttachment("x-gbm-user-id", previous);
            }
        }
    }

    private AppException denied() {
        return new AppException(ResponseCode.REFUND_ACCESS_DENIED.getCode(),
                ResponseCode.REFUND_ACCESS_DENIED.getInfo(), ResponseCode.REFUND_ACCESS_DENIED.getCategory());
    }
}
