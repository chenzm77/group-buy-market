package com.github.chenzm77.payment.app.service;

import com.github.chenzm77.payment.api.dto.*;
import com.github.chenzm77.payment.app.integration.outbound.event.PaymentRefundedEvent;
import com.github.chenzm77.payment.app.integration.outbound.event.PaymentSucceededEvent;
import com.github.chenzm77.payment.domain.event.DomainEventPublisher;
import com.github.chenzm77.payment.domain.payment.model.PayNotifyResult;
import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;
import com.github.chenzm77.payment.domain.service.PaymentDomainService;
import com.github.chenzm77.payment.types.common.Constants;
import com.github.chenzm77.payment.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;

@Service
public class PaymentApplicationService {

    @Resource
    private PaymentDomainService paymentDomainService;

    @Resource
    private DomainEventPublisher domainEventPublisher;

    @Transactional
    public CreatePaymentResponseDTO createPayment(CreatePaymentCommandDTO request, Long userId) {
        PaymentOrder paymentOrder = paymentDomainService.createPayment(
                request.getOrderId(),
                request.getChannel() == null ? Constants.PaymentChannel.ALIPAY : request.getChannel(),
                userId);
        return toCreateResponse(paymentOrder);
    }

    @Transactional
    public String handleAlipayNotify(AlipayNotifyCommandDTO request) {
        PayNotifyResult result = paymentDomainService.handleAlipayNotify(request.getParams());
        if (result.getPaymentOrder() == null) {
            return "success";
        }
        // 只有真实状态变更才发布 PaymentSucceeded（精确 Tag）
        if (result.isStatusChanged()) {
            PaymentOrder order = result.getPaymentOrder();
            domainEventPublisher.publish(Constants.MqTopic.PAYMENT_EVENT, Constants.MqTag.PAYMENT_SUCCEEDED,
                    new PaymentSucceededEvent(order.getOrderId(), order.getPaymentNo()));
        }
        return "success";
    }

    @Transactional
    public RefundPaymentResponseDTO refundPayment(RefundPaymentCommandDTO request) {
        PaymentOrder before = paymentDomainService.getByOrderId(request.getOrderId());
        PaymentOrder paymentOrder = paymentDomainService.refundPayment(
                request.getOrderId(), request.getRefundNo(), request.getRefundReason());
        // v2.1：退款首次状态变化（→REFUNDED）才发布 PaymentRefunded
        boolean firstRefunded = before != null
                && !Constants.PaymentStatus.REFUNDED.equals(before.getStatus())
                && Constants.PaymentStatus.REFUNDED.equals(paymentOrder.getStatus());
        if (firstRefunded) {
            domainEventPublisher.publish(Constants.MqTopic.PAYMENT_EVENT, Constants.MqTag.PAYMENT_REFUNDED,
                    new PaymentRefundedEvent(request.getRefundNo(), paymentOrder.getOrderId(), paymentOrder.getPaymentNo()));
        }
        return toRefundResponse(paymentOrder);
    }

    public PaymentDTO queryPayment(QueryPaymentRequestDTO request) {
        PaymentOrder paymentOrder = request.getPaymentNo() != null
                ? paymentDomainService.getByPaymentNo(request.getPaymentNo())
                : paymentDomainService.getByOrderId(request.getOrderId());
        if (paymentOrder == null) {
            throw new AppException(
                    ResponseCode.PAYMENT_NOT_FOUND.getCode(),
                    ResponseCode.PAYMENT_NOT_FOUND.getInfo(),
                    ResponseCode.PAYMENT_NOT_FOUND.getCategory());
        }
        return toPaymentDTO(paymentOrder);
    }

    private CreatePaymentResponseDTO toCreateResponse(PaymentOrder paymentOrder) {
        return CreatePaymentResponseDTO.builder()
                .paymentId(paymentOrder.getId())
                .orderId(paymentOrder.getOrderId())
                .paymentNo(paymentOrder.getPaymentNo())
                .channel(paymentOrder.getChannel())
                .status(paymentOrder.getStatus())
                .payForm(paymentOrder.getPayForm())
                .payUrl(paymentOrder.getPayUrl())
                .build();
    }

    private RefundPaymentResponseDTO toRefundResponse(PaymentOrder paymentOrder) {
        return RefundPaymentResponseDTO.builder()
                .paymentId(paymentOrder.getId())
                .orderId(paymentOrder.getOrderId())
                .paymentNo(paymentOrder.getPaymentNo())
                .status(paymentOrder.getStatus())
                .channelOrderNo(paymentOrder.getChannelOrderNo())
                .build();
    }

    private PaymentDTO toPaymentDTO(PaymentOrder paymentOrder) {
        return PaymentDTO.builder()
                .paymentId(paymentOrder.getId())
                .orderId(paymentOrder.getOrderId())
                .paymentNo(paymentOrder.getPaymentNo())
                .channel(paymentOrder.getChannel())
                .amount(paymentOrder.getAmount())
                .subject(paymentOrder.getSubject())
                .payForm(paymentOrder.getPayForm())
                .payUrl(paymentOrder.getPayUrl())
                .status(paymentOrder.getStatus())
                .channelOrderNo(paymentOrder.getChannelOrderNo())
                .channelResponse(paymentOrder.getChannelResponse())
                .callbackTime(paymentOrder.getCallbackTime())
                .createTime(paymentOrder.getCreateTime())
                .updateTime(paymentOrder.getUpdateTime())
                .build();
    }
}
