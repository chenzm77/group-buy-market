package com.github.chenzm77.order.api;

import com.github.chenzm77.order.api.dto.*;
import com.github.chenzm77.order.api.response.Response;

public interface IOrderService {

    Response<CreateOrderResponseDTO> createOrder(CreateOrderCommandDTO request);

    Response<OrderDTO> queryOrder(QueryOrderRequestDTO request);

    Response<Void> cancelOrder(CancelOrderCommandDTO request);

    // ===== 内部 RPC：状态推进接口 =====

    Response<Void> handlePaymentSuccess(IdCommandDTO request);

    Response<Void> handleGroupSuccess(IdCommandDTO request);

    Response<Void> handleTeamTimeout(IdCommandDTO request);

    Response<Void> markShipped(IdCommandDTO request);

    Response<Void> markReceived(IdCommandDTO request);

    Response<Void> markRefundApplying(IdCommandDTO request);

    Response<Void> markRefunding(IdCommandDTO request);

    Response<Void> markRefunded(IdCommandDTO request);
}
