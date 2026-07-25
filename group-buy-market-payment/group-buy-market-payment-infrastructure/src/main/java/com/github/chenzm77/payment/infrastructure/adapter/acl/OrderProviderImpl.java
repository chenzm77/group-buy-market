package com.github.chenzm77.payment.infrastructure.adapter.acl;

import com.github.chenzm77.order.api.IOrderService;
import com.github.chenzm77.order.api.dto.QueryOrderRequestDTO;
import com.github.chenzm77.payment.domain.acl.OrderProvider;
import com.github.chenzm77.payment.types.enums.ResponseCode;
import com.github.chenzm77.payment.types.exception.AppException;
import lombok.var;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

@Component
public class OrderProviderImpl implements OrderProvider {

    @DubboReference(version = "1.0.0")
    private IOrderService orderService;

    @Override
    public OrderInfo getOrderInfo(Long orderId) {
        var resp = orderService.queryOrder(QueryOrderRequestDTO.builder().orderId(orderId).build());
        if (!com.github.chenzm77.order.types.enums.ResponseCode.SUCCESS.getCode().equals(resp.getCode())) {
            throw new AppException(ResponseCode.ORDER_STATUS_INVALID.getCode(), resp.getMsg());
        }
        var data = resp.getData();
        return OrderInfo.builder()
                .orderId(data.getOrderId())
                .userId(data.getUserId())
                .orderType(data.getOrderType())
                .skuId(data.getSkuId())
                .amount(data.getAmount())
                .status(data.getStatus())
                .build();
    }
}
