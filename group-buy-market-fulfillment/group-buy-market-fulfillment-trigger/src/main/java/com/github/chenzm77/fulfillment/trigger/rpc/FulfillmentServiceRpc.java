package com.github.chenzm77.fulfillment.trigger.rpc;

import com.github.chenzm77.fulfillment.api.IFulfillmentService;
import com.github.chenzm77.fulfillment.api.dto.*;
import com.github.chenzm77.fulfillment.app.service.FulfillmentApplicationService;
import org.apache.dubbo.config.annotation.DubboService;
import com.github.chenzm77.fulfillment.trigger.Application;

import jakarta.annotation.Resource;

@DubboService(version = Application.SERVICE_VERSION)
public class FulfillmentServiceRpc implements IFulfillmentService {

    @Resource
    private FulfillmentApplicationService fulfillmentApplicationService;

    @Override
    public void shipFulfillment(ShipFulfillmentCommandDTO request) {
        fulfillmentApplicationService.shipFulfillment(request);
    }

    @Override
    public void arriveFulfillment(ArriveFulfillmentCommandDTO request) {
        fulfillmentApplicationService.arriveFulfillment(request);
    }

    @Override
    public FulfillmentDTO queryFulfillment(QueryFulfillmentRequestDTO request) {
        return fulfillmentApplicationService.queryFulfillment(request);
    }

}
