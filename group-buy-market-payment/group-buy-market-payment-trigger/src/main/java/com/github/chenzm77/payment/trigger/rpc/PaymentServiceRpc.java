package com.github.chenzm77.payment.trigger.rpc;

import com.github.chenzm77.payment.api.IPaymentService;
import com.github.chenzm77.payment.api.dto.*;
import com.github.chenzm77.payment.app.service.PaymentApplicationService;
import com.github.chenzm77.payment.app.service.PaymentReconciliationService;
import com.github.chenzm77.payment.app.service.PaymentRefundApplicationService;
import com.github.chenzm77.payment.trigger.context.RpcUserContext;
import org.apache.dubbo.config.annotation.DubboService;
import com.github.chenzm77.payment.trigger.Application;

import jakarta.annotation.Resource;

@DubboService(version = Application.SERVICE_VERSION)
public class PaymentServiceRpc implements IPaymentService {

    @Resource
    private PaymentApplicationService paymentApplicationService;

    @Resource
    private PaymentRefundApplicationService paymentRefundApplicationService;

    @Resource
    private PaymentReconciliationService paymentReconciliationService;

    @Resource
    private RpcUserContext rpcUserContext;

    @Override
    public CreatePaymentResponseDTO createPayment(CreatePaymentCommandDTO request) {
        Long userId = rpcUserContext.getUserIdRequired();
        return paymentApplicationService.createPayment(request, userId);
    }

    @Override
    public RefundPaymentResponseDTO refundPayment(RefundPaymentCommandDTO request) {
        return paymentRefundApplicationService.refundPayment(request);
    }

    @Override
    public PaymentDecisionDTO queryPaymentDecision(Long orderId, long deadlineAt) {
        return paymentReconciliationService.queryPaymentDecision(orderId, deadlineAt);
    }

    @Override
    public PaymentDTO queryPayment(QueryPaymentRequestDTO request) {
        return paymentApplicationService.queryPayment(request, rpcUserContext.getUserIdRequired());
    }

    @Override
    public String handleAlipayNotify(AlipayNotifyCommandDTO request) {
        return paymentApplicationService.handleAlipayNotify(request);
    }

    @Override
    public java.util.List<RefundReviewDTO> listRefundReviews(ListRefundReviewsRequestDTO request) {
        rpcUserContext.requireAdmin();
        return paymentRefundApplicationService.listRefundReviews(request);
    }

    @Override
    public void retryReviewedRefund(RetryReviewedRefundDTO request) {
        rpcUserContext.requireAdmin();
        paymentRefundApplicationService.retryReviewedRefund(request);
    }
}
