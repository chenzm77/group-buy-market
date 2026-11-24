package com.github.chenzm77.fulfillment.infrastructure.adapter.acl;

import com.github.chenzm77.fulfillment.domain.acl.OrderProvider;
import com.github.chenzm77.order.api.IOrderService;
import com.github.chenzm77.order.api.dto.OrderDTO;
import com.github.chenzm77.order.api.dto.QueryOrderRequestDTO;

import java.util.function.Supplier;

public class OrderProviderImpl implements OrderProvider {

    private final Supplier<IOrderService> selectedOrderService;

    public OrderProviderImpl(Supplier<IOrderService> selectedOrderService) {
        this.selectedOrderService = selectedOrderService;
    }

    @Override
    public OrderInfo getOrderInfo(Long orderId) {
        OrderDTO data = selectedOrderService.get().queryOrder(
                QueryOrderRequestDTO.builder().orderId(orderId).build());
        return OrderInfo.builder()
                .orderId(data.getOrderId()).userId(data.getUserId())
                .status(data.getStatus()).addressId(data.getAddressId()).build();
    }
}
