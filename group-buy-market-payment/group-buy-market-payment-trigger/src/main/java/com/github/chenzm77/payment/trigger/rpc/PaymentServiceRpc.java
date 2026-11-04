package com.github.chenzm77.payment.trigger.rpc;

import com.github.chenzm77.payment.api.IPaymentService;
import com.github.chenzm77.payment.api.dto.*;
import com.github.chenzm77.payment.app.service.PaymentApplicationService;
import com.github.chenzm77.payment.trigger.context.RpcUserContext;
import jakarta.annotation.Resource;
import org.apache.dubbo.config.annotation.DubboService;

@DubboService(version = "1.0.0")
public class PaymentServiceRpc implements IPaymentService {

    @Resource
    private PaymentApplicationService paymentApplicationService;

    @Resource
    private RpcUserContext rpcUserContext;

    @Override
    public CreatePaymentResponseDTO createPayment(CreatePaymentCommandDTO request) {
        Long userId = rpcUserContext.getUserIdRequired();
        return PaymentRpcAssembler.toCreateResponse(
                paymentApplicationService.createPayment(request.getOrderId(), request.getChannel(), userId));
    }

    @Override
    public RefundPaymentResponseDTO refundPayment(RefundPaymentCommandDTO request) {
        return PaymentRpcAssembler.toRefundResponse(
                paymentApplicationService.refundPayment(
                        request.getOrderId(),
                        request.getRefundNo(),
                        request.getRefundReason()));
    }

    @Override
    public PaymentDTO queryPayment(QueryPaymentRequestDTO request) {
        return PaymentRpcAssembler.toPaymentDTO(
                paymentApplicationService.queryPayment(
                        request.getOrderId(),
                        request.getPaymentNo(),
                        rpcUserContext.getUserIdRequired()));
    }

    @Override
    public String handleAlipayNotify(AlipayNotifyCommandDTO request) {
        return paymentApplicationService.handleAlipayNotify(request.getParams());
    }
}
