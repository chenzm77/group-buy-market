package com.github.chenzm77.order.api;

import com.github.chenzm77.order.api.dto.*;
import com.github.chenzm77.order.api.response.Response;

public interface IOrderService {

    Response<CreateOrderResponseDTO> createOrder(CreateOrderCommandDTO request);

    Response<OrderDTO> queryOrder(QueryOrderRequestDTO request);

    Response<Void> cancelOrder(CancelOrderCommandDTO request);
}
