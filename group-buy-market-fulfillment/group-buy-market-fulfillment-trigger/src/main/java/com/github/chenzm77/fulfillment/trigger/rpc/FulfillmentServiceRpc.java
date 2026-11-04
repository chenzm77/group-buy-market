package com.github.chenzm77.fulfillment.trigger.rpc;

import com.github.chenzm77.fulfillment.api.IFulfillmentService;
import com.github.chenzm77.fulfillment.api.dto.*;
import com.github.chenzm77.fulfillment.app.service.FulfillmentApplicationService;
import jakarta.annotation.Resource;
import org.apache.dubbo.config.annotation.DubboService;

@DubboService(version = "1.0.0")
public class FulfillmentServiceRpc implements IFulfillmentService {

    @Resource
    private FulfillmentApplicationService fulfillmentApplicationService;

    @Override
    public void shipFulfillment(ShipFulfillmentCommandDTO request) {
        fulfillmentApplicationService.shipFulfillment(
                request.getOrderId(),
                request.getLogisticsCompany(),
                request.getLogisticsNo());
    }

    @Override
    public void arriveFulfillment(ArriveFulfillmentCommandDTO request) {
        fulfillmentApplicationService.arriveFulfillment(request.getOrderId());
    }

    @Override
    public FulfillmentDTO queryFulfillment(QueryFulfillmentRequestDTO request) {
        return FulfillmentRpcAssembler.toResponse(fulfillmentApplicationService.queryFulfillment(request.getOrderId()));
    }
}
