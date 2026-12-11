package com.github.chenzm77.fulfillment.trigger.rpc;

import com.github.chenzm77.fulfillment.api.IFulfillmentService;
import com.github.chenzm77.fulfillment.api.dto.*;
import com.github.chenzm77.fulfillment.app.service.FulfillmentApplicationService;
import com.github.chenzm77.fulfillment.trigger.context.RpcUserContext;
import java.util.List;
import org.apache.dubbo.config.annotation.DubboService;
import com.github.chenzm77.fulfillment.trigger.Application;

import jakarta.annotation.Resource;

@DubboService(version = Application.SERVICE_VERSION)
public class FulfillmentServiceRpc implements IFulfillmentService {

    @Resource
    private FulfillmentApplicationService fulfillmentApplicationService;
    @Resource
    private RpcUserContext rpcUserContext;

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

    @Override
    public List<FulfillmentDTO> listFulfillments(ListFulfillmentsRequestDTO request) {
        return fulfillmentApplicationService.listFulfillments(request);
    }

    @Override
    public FulfillmentDTO queryMyFulfillment(QueryFulfillmentRequestDTO request) {
        return fulfillmentApplicationService.queryMyFulfillment(request, rpcUserContext.getUserIdRequired());
    }

    @Override
    public void receiveFulfillment(ReceiveFulfillmentCommandDTO request) {
        fulfillmentApplicationService.receiveFulfillment(request, rpcUserContext.getUserIdRequired());
    }
}
