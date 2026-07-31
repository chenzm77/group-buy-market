package com.github.chenzm77.order.api;

import com.github.chenzm77.order.api.dto.*;

/** Order RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IOrderService {

    CreateOrderResponseDTO createOrder(CreateOrderCommandDTO request);

    OrderDTO queryOrder(QueryOrderRequestDTO request);

    void cancelOrder(CancelOrderCommandDTO request);
}
