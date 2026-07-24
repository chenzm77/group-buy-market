package com.github.chenzm77.fulfillment.infrastructure.adapter.acl;

import com.github.chenzm77.fulfillment.domain.acl.OrderProvider;
import com.github.chenzm77.order.api.IOrderService;
import com.github.chenzm77.order.api.dto.QueryOrderRequestDTO;
import com.github.chenzm77.fulfillment.types.enums.ResponseCode;
import com.github.chenzm77.fulfillment.types.exception.AppException;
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
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), resp.getMsg());
        }
        var data = resp.getData();
        return OrderInfo.builder().orderId(data.getOrderId()).userId(data.getUserId()).status(data.getStatus()).addressId(data.getAddressId()).build();
    }
}
