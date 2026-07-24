package com.github.chenzm77.payment.trigger.rpc;

import com.github.chenzm77.payment.api.IPaymentService;
import com.github.chenzm77.payment.api.dto.CreatePaymentCommandDTO;
import com.github.chenzm77.payment.api.dto.CreatePaymentResponseDTO;
import com.github.chenzm77.payment.api.dto.PaymentDTO;
import com.github.chenzm77.payment.api.dto.QueryPaymentRequestDTO;
import com.github.chenzm77.payment.api.dto.RefundPaymentCommandDTO;
import com.github.chenzm77.payment.api.dto.RefundPaymentResponseDTO;
import com.github.chenzm77.payment.api.response.Response;
import com.github.chenzm77.payment.app.service.PaymentApplicationService;
import com.github.chenzm77.payment.types.enums.ResponseCode;
import com.github.chenzm77.payment.types.exception.AppException;
import org.apache.dubbo.config.annotation.DubboService;

import javax.annotation.Resource;

@DubboService(version = "1.0.0")
public class PaymentServiceRpc implements IPaymentService {

    @Resource
    private PaymentApplicationService paymentApplicationService;

    @Override
    public Response<CreatePaymentResponseDTO> createPayment(CreatePaymentCommandDTO request) {
        try {
            return Response.success(paymentApplicationService.createPayment(request));
        } catch (AppException e) {
            return Response.fail(e.getCode(), e.getMessage());
        } catch (Exception e) {
            return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo());
        }
    }

    @Override
    public Response<RefundPaymentResponseDTO> refundPayment(RefundPaymentCommandDTO request) {
        try {
            return Response.success(paymentApplicationService.refundPayment(request));
        } catch (AppException e) {
            return Response.fail(e.getCode(), e.getMessage());
        } catch (Exception e) {
            return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo());
        }
    }

    @Override
    public Response<PaymentDTO> queryPayment(QueryPaymentRequestDTO request) {
        try {
            return Response.success(paymentApplicationService.queryPayment(request));
        } catch (AppException e) {
            return Response.fail(e.getCode(), e.getMessage());
        } catch (Exception e) {
            return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo());
        }
    }
}
