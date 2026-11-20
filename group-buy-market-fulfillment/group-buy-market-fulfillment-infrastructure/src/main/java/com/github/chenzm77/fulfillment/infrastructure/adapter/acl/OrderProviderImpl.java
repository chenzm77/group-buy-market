package com.github.chenzm77.fulfillment.infrastructure.adapter.acl;

import com.github.chenzm77.fulfillment.domain.acl.OrderProvider;
import com.github.chenzm77.order.api.v1_0_0.IOrderService;
import com.github.chenzm77.order.api.v1_0_0.dto.OrderDTO;
import com.github.chenzm77.order.api.v1_0_0.dto.QueryOrderRequestDTO;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

@Component
public class OrderProviderImpl implements OrderProvider {

    @DubboReference(version = IOrderService.VERSION, check = false)
    private IOrderService orderService;

    @Override
    public OrderInfo getOrderInfo(Long orderId) {
        OrderDTO data = orderService.queryOrder(
                QueryOrderRequestDTO.builder().orderId(orderId).build());
        return OrderInfo.builder()
                .orderId(data.getOrderId()).userId(data.getUserId())
                .status(data.getStatus()).addressId(data.getAddressId()).build();
    }
}
