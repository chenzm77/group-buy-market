package com.github.chenzm77.fulfillment.trigger.rpc;

import com.github.chenzm77.fulfillment.api.IFulfillmentService;
import com.github.chenzm77.fulfillment.api.dto.*;
import com.github.chenzm77.fulfillment.app.service.FulfillmentApplicationService;
import org.apache.dubbo.config.annotation.DubboService;

import javax.annotation.Resource;

@DubboService(version = "1.0.0")
public class FulfillmentServiceRpc implements IFulfillmentService {

    @Resource
    private FulfillmentApplicationService fulfillmentApplicationService;

    @Override
    public void createFulfillment(CreateFulfillmentCommandDTO request) {
        fulfillmentApplicationService.createFulfillment(request);
    }

    @Override
    public void shipFulfillment(ShipFulfillmentCommandDTO request) {
        fulfillmentApplicationService.shipFulfillment(request);
    }

    @Override
    public void receiveFulfillment(ReceiveFulfillmentCommandDTO request) {
        fulfillmentApplicationService.receiveFulfillment(request);
    }

    @Override
    public void refundFulfillment(RefundFulfillmentCommandDTO request) {
        fulfillmentApplicationService.refundFulfillment(request);
    }

    @Override
    public FulfillmentDTO queryFulfillment(QueryFulfillmentRequestDTO request) {
        return fulfillmentApplicationService.queryFulfillment(request);
    }
}
