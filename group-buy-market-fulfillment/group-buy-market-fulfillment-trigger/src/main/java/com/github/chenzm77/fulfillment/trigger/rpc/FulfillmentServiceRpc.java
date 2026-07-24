package com.github.chenzm77.fulfillment.trigger.rpc;

import com.github.chenzm77.fulfillment.api.IFulfillmentService;
import com.github.chenzm77.fulfillment.api.dto.*;
import com.github.chenzm77.fulfillment.api.response.Response;
import com.github.chenzm77.fulfillment.app.service.FulfillmentApplicationService;
import com.github.chenzm77.fulfillment.types.enums.ResponseCode;
import com.github.chenzm77.fulfillment.types.exception.AppException;
import org.apache.dubbo.config.annotation.DubboService;

import javax.annotation.Resource;

@DubboService(version = "1.0.0")
public class FulfillmentServiceRpc implements IFulfillmentService {

    @Resource
    private FulfillmentApplicationService fulfillmentApplicationService;

    @Override
    public Response<Void> createFulfillment(CreateFulfillmentCommandDTO request) {
        try { fulfillmentApplicationService.createFulfillment(request); return Response.success(null);} catch (AppException e) { return Response.fail(e.getCode(), e.getMessage()); } catch (Exception e) { return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo()); }
    }

    @Override
    public Response<Void> shipFulfillment(ShipFulfillmentCommandDTO request) {
        try { fulfillmentApplicationService.shipFulfillment(request); return Response.success(null);} catch (AppException e) { return Response.fail(e.getCode(), e.getMessage()); } catch (Exception e) { return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo()); }
    }

    @Override
    public Response<Void> receiveFulfillment(ReceiveFulfillmentCommandDTO request) {
        try { fulfillmentApplicationService.receiveFulfillment(request); return Response.success(null);} catch (AppException e) { return Response.fail(e.getCode(), e.getMessage()); } catch (Exception e) { return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo()); }
    }

    @Override
    public Response<Void> refundFulfillment(RefundFulfillmentCommandDTO request) {
        try { fulfillmentApplicationService.refundFulfillment(request); return Response.success(null);} catch (AppException e) { return Response.fail(e.getCode(), e.getMessage()); } catch (Exception e) { return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo()); }
    }

    @Override
    public Response<FulfillmentDTO> queryFulfillment(QueryFulfillmentRequestDTO request) {
        try { return Response.success(fulfillmentApplicationService.queryFulfillment(request)); } catch (AppException e) { return Response.fail(e.getCode(), e.getMessage()); } catch (Exception e) { return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo()); }
    }
}
