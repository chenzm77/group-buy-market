package com.github.chenzm77.fulfillment.infrastructure.adapter.acl;

import com.github.chenzm77.fulfillment.domain.acl.OrderProvider;
import com.github.chenzm77.order.api.IOrderService;
import com.github.chenzm77.order.api.dto.OrderDTO;
import com.github.chenzm77.order.api.dto.QueryOrderRequestDTO;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

@Component
public class OrderProviderImpl implements OrderProvider {

    @DubboReference(version = "1.0.0", check = false)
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
