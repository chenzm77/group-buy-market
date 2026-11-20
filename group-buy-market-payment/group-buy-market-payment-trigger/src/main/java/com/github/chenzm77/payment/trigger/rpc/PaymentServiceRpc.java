package com.github.chenzm77.payment.trigger.rpc;

import com.github.chenzm77.payment.api.v1_0_0.IPaymentService;
import com.github.chenzm77.payment.api.v1_0_0.dto.*;
import com.github.chenzm77.payment.app.service.PaymentApplicationService;
import com.github.chenzm77.payment.trigger.context.RpcUserContext;
import org.apache.dubbo.config.annotation.DubboService;
import com.github.chenzm77.payment.trigger.Application;

import jakarta.annotation.Resource;

@DubboService(version = Application.SERVICE_VERSION)
public class PaymentServiceRpc implements IPaymentService {

    @Resource
    private PaymentApplicationService paymentApplicationService;

    @Resource
    private RpcUserContext rpcUserContext;

    @Override
    public CreatePaymentResponseDTO createPayment(CreatePaymentCommandDTO request) {
        Long userId = rpcUserContext.getUserIdRequired();
        return paymentApplicationService.createPayment(request, userId);
    }

    @Override
    public RefundPaymentResponseDTO refundPayment(RefundPaymentCommandDTO request) {
        return paymentApplicationService.refundPayment(request);
    }

    @Override
    public PaymentDTO queryPayment(QueryPaymentRequestDTO request) {
        return paymentApplicationService.queryPayment(request, rpcUserContext.getUserIdRequired());
    }

    @Override
    public String handleAlipayNotify(AlipayNotifyCommandDTO request) {
        return paymentApplicationService.handleAlipayNotify(request);
    }
}
