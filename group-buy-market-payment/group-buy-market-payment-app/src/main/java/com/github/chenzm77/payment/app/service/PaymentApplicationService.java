package com.github.chenzm77.payment.app.service;

import com.github.chenzm77.payment.api.dto.*;
import com.github.chenzm77.payment.app.integration.inbound.command.RefundPaymentCommandMessage;
import com.github.chenzm77.payment.app.integration.outbound.event.PaymentRefundedEvent;
import com.github.chenzm77.payment.app.integration.outbound.event.PaymentSucceededEvent;
import com.github.chenzm77.payment.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.payment.domain.payment.model.PayNotifyResult;
import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;
import com.github.chenzm77.payment.domain.service.PaymentDomainService;
import com.github.chenzm77.payment.types.common.Constants;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentApplicationService {

    @Resource
    private PaymentDomainService paymentDomainService;

    @Resource
    private IntegrationMessagePublisher integrationMessagePublisher;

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
            long paidAt = result.getPaidAt() == null ? System.currentTimeMillis() : result.getPaidAt();
            integrationMessagePublisher.publish(Constants.MqTopic.PAYMENT_EVENT, Constants.MqTag.PAYMENT_SUCCEEDED,
                    new PaymentSucceededEvent(order.getOrderId(), order.getPaymentNo(), order.getAmount(), order.getChannel(), paidAt),
                    String.valueOf(order.getOrderId()), "PaymentSucceeded:" + order.getPaymentNo(), String.valueOf(order.getOrderId()));
        }
        return "success";
    }

    @Transactional
    public RefundPaymentResponseDTO refundPayment(RefundPaymentCommandDTO request) {
        return toRefundResponse(refundPayment(request.getOrderId(), request.getRefundNo(), request.getRefundReason()));
    }

    @Transactional
    public void handleRefundPayment(RefundPaymentCommandMessage message) {
        refundPayment(message.getOrderId(), message.getRefundNo(), message.getRefundReason());
    }

    private PaymentOrder refundPayment(Long orderId, String refundNo, String refundReason) {
        PaymentOrder before = paymentDomainService.getByOrderId(orderId);
        PaymentOrder paymentOrder = paymentDomainService.refundPayment(
                orderId, refundNo, refundReason);
        // v2.1：退款首次状态变化（→REFUNDED）才发布 PaymentRefunded
        boolean firstRefunded = before != null
                && !Constants.PaymentStatus.REFUNDED.equals(before.getStatus())
                && Constants.PaymentStatus.REFUNDED.equals(paymentOrder.getStatus());
        if (firstRefunded) {
            integrationMessagePublisher.publish(Constants.MqTopic.PAYMENT_EVENT, Constants.MqTag.PAYMENT_REFUNDED,
                    new PaymentRefundedEvent(refundNo, paymentOrder.getOrderId(), paymentOrder.getPaymentNo()),
                    String.valueOf(paymentOrder.getOrderId()), "PaymentRefunded:" + refundNo, String.valueOf(paymentOrder.getOrderId()));
        }
        return paymentOrder;
    }

    public PaymentDTO queryPayment(QueryPaymentRequestDTO request, Long userId) {
        return toPaymentDTO(paymentDomainService.getUserPayment(request.getOrderId(), request.getPaymentNo(), userId));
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
