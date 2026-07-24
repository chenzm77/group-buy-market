package com.github.chenzm77.fulfillment.api;

import com.github.chenzm77.fulfillment.api.dto.*;
import com.github.chenzm77.fulfillment.api.response.Response;

public interface IFulfillmentService {
    Response<Void> createFulfillment(CreateFulfillmentCommandDTO request);
    Response<Void> shipFulfillment(ShipFulfillmentCommandDTO request);
    Response<Void> receiveFulfillment(ReceiveFulfillmentCommandDTO request);
    Response<Void> refundFulfillment(RefundFulfillmentCommandDTO request);
    Response<FulfillmentDTO> queryFulfillment(QueryFulfillmentRequestDTO request);
}
