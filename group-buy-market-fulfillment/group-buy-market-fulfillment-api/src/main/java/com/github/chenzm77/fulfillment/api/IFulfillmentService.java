package com.github.chenzm77.fulfillment.api;

import com.github.chenzm77.fulfillment.api.dto.*;

/** Fulfillment RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IFulfillmentService {
    void createFulfillment(CreateFulfillmentCommandDTO request);
    void shipFulfillment(ShipFulfillmentCommandDTO request);
    void receiveFulfillment(ReceiveFulfillmentCommandDTO request);
    void refundFulfillment(RefundFulfillmentCommandDTO request);
    FulfillmentDTO queryFulfillment(QueryFulfillmentRequestDTO request);
}