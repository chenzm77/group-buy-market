package com.github.chenzm77.order.api;

import com.github.chenzm77.common.exception.AppException;

import com.github.chenzm77.order.api.dto.*;

/** Order RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IOrderService {

    CreateOrderResponseDTO createOrder(CreateOrderCommandDTO request) throws AppException;

    OrderDTO queryOrder(QueryOrderRequestDTO request) throws AppException;

    void cancelOrder(CancelOrderCommandDTO request) throws AppException;

    /** 创建决策只读查询（供三参与者对账；不改变租约，无需用户上下文） */
    OrderCreationDecisionDTO queryOrderCreationDecision(Long orderId) throws AppException;
}
