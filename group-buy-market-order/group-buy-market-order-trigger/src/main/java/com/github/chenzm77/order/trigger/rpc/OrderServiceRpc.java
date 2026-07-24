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
        } catch (AppException e) {
            return Response.fail(e.getCode(), e.getMessage());
        } catch (Exception e) {
            return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo());
        }
    }

    @Override
    public Response<OrderDTO> queryOrder(QueryOrderRequestDTO r) {
        try {
            return Response.success(orderApplicationService.queryOrder(r));
        } catch (AppException e) {
            return Response.fail(e.getCode(), e.getMessage());
        } catch (Exception e) {
            return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo());
        }
    }

    @Override
    public Response<Void> cancelOrder(CancelOrderCommandDTO r) {
        try {
            orderApplicationService.cancelOrder(r);
            return Response.success(null);
        } catch (AppException e) {
            return Response.fail(e.getCode(), e.getMessage());
        } catch (Exception e) {
            return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo());
        }
    }
}
