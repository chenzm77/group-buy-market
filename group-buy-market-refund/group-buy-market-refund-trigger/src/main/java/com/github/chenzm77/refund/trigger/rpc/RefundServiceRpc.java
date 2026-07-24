package com.github.chenzm77.refund.trigger.rpc;

import com.github.chenzm77.refund.api.IRefundService;
import com.github.chenzm77.refund.api.dto.*;
import com.github.chenzm77.refund.api.response.Response;
import com.github.chenzm77.refund.app.service.RefundApplicationService;
import com.github.chenzm77.refund.types.enums.ResponseCode;
import com.github.chenzm77.refund.types.exception.AppException;
import org.apache.dubbo.config.annotation.DubboService;

import javax.annotation.Resource;

@DubboService(version = "1.0.0")
public class RefundServiceRpc implements IRefundService {

    @Resource
    private RefundApplicationService refundApplicationService;

    @Override
    public Response<ApplyRefundResponseDTO> applyForRefundOrder(ApplyRefundCommandDTO request) {
        try { return Response.success(refundApplicationService.applyForRefundOrder(request)); } catch (AppException e) { return Response.fail(e.getCode(), e.getMessage()); } catch (Exception e) { return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo()); }
    }

    @Override
    public Response<Void> approveRefund(ApproveRefundCommandDTO request) {
        try { refundApplicationService.approveRefund(request); return Response.success(null);} catch (AppException e) { return Response.fail(e.getCode(), e.getMessage()); } catch (Exception e) { return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo()); }
    }

    @Override
    public Response<Void> rejectRefund(RejectRefundCommandDTO request) {
        try { refundApplicationService.rejectRefund(request); return Response.success(null);} catch (AppException e) { return Response.fail(e.getCode(), e.getMessage()); } catch (Exception e) { return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo()); }
    }

    @Override
    public Response<Void> executeRefund(ExecuteRefundCommandDTO request) {
        try { refundApplicationService.executeRefund(request); return Response.success(null);} catch (AppException e) { return Response.fail(e.getCode(), e.getMessage()); } catch (Exception e) { return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo()); }
    }

    @Override
    public Response<RefundDTO> queryRefund(QueryRefundRequestDTO request) {
        try { return Response.success(refundApplicationService.queryRefund(request)); } catch (AppException e) { return Response.fail(e.getCode(), e.getMessage()); } catch (Exception e) { return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo()); }
    }
}
