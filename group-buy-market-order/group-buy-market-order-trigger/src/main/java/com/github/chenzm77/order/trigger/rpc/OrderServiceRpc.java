package com.github.chenzm77.order.trigger.rpc;

import com.github.chenzm77.order.api.IOrderService;
import com.github.chenzm77.order.api.dto.*;
import com.github.chenzm77.order.api.response.Response;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.order.types.exception.AppException;
import org.apache.dubbo.config.annotation.DubboService;

import javax.annotation.Resource;

@DubboService(version = "1.0.0")
public class OrderServiceRpc implements IOrderService {

    @Resource
    private OrderApplicationService orderApplicationService;

    @Override
    public Response<CreateOrderResponseDTO> createOrder(CreateOrderCommandDTO r) {
        try {
            return Response.success(orderApplicationService.createOrder(r));
        }
        catch (AppException e) {
            return Response.fail(e.getCode(), e.getMessage());
        }
        catch (Exception e) {
            return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo());
        }
    }
    @Override public Response<OrderDTO> queryOrder(QueryOrderRequestDTO r) {
        try {
            return Response.success(orderApplicationService.queryOrder(r));
        }
        catch (AppException e) {
            return Response.fail(e.getCode(), e.getMessage());
        }
        catch (Exception e) {
            return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo());
        }
    }
    @Override public Response<Void> cancelOrder(CancelOrderCommandDTO r) {
        return exec(() -> orderApplicationService.cancelOrder(r));
    }
    @Override public Response<Void> handlePaymentSuccess(IdCommandDTO r) {
        return exec(() -> orderApplicationService.handlePaymentSuccess(r.getId()));
    }
    @Override public Response<Void> handleGroupSuccess(IdCommandDTO r) {
        return exec(() -> orderApplicationService.handleGroupSuccessForOrder(r.getId()));
    }
    @Override public Response<Void> handleTeamTimeout(IdCommandDTO r) {
        return exec(() -> orderApplicationService.handleTeamTimeout(r.getId()));
    }
    @Override public Response<Void> markShipped(IdCommandDTO r) {
        return exec(() -> orderApplicationService.markShipped(r.getId()));
    }
    @Override public Response<Void> markReceived(IdCommandDTO r) {
        return exec(() -> orderApplicationService.markReceived(r.getId()));
    }
    @Override public Response<Void> markRefundApplying(IdCommandDTO r) {
        return exec(() -> orderApplicationService.markRefundApplying(r.getId()));
    }
    @Override public Response<Void> markRefunding(IdCommandDTO r) {
        return exec(() -> orderApplicationService.markRefunding(r.getId()));
    }
    @Override public Response<Void> markRefunded(IdCommandDTO r) {
        return exec(() -> orderApplicationService.markRefunded(r.getId()));
    }

    private Response<Void> exec(Cmd c) {
        try {
            c.run();
            return Response.success(null);
        }
    catch (AppException e) {
            return Response.fail(e.getCode(), e.getMessage());
        }
    catch (Exception e) {
            return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo());
        }
    }
    @FunctionalInterface private interface Cmd {
        void run();
    }
}
