package com.github.chenzm77.payment.app.service;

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
    public PaymentOrder createPayment(Long orderId, String channel, Long userId) {
        PaymentOrder paymentOrder = paymentDomainService.createPayment(
                orderId,
                channel == null ? Constants.PaymentChannel.ALIPAY : channel,
                userId);
        return paymentOrder;
    }

    @Transactional
    public String handleAlipayNotify(java.util.Map<String, String> params) {
        PayNotifyResult result = paymentDomainService.handleAlipayNotify(params);
        if (result.getPaymentOrder() == null) {
            return "success";
        }
        // 只有真实状态变更才发布 PaymentSucceeded（精确 Tag）
        if (result.isStatusChanged()) {
            PaymentOrder order = result.getPaymentOrder();
            integrationMessagePublisher.publish(Constants.MqTopic.PAYMENT_EVENT, Constants.MqTag.PAYMENT_SUCCEEDED,
                    new PaymentSucceededEvent(order.getOrderId(), order.getPaymentNo()),
                    String.valueOf(order.getOrderId()), "PaymentSucceeded:" + order.getPaymentNo(), String.valueOf(order.getOrderId()));
        }
        return "success";
    }

    @Transactional
    public PaymentOrder refundPayment(Long orderId, String refundNo, String refundReason) {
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

    public PaymentOrder queryPayment(Long orderId, String paymentNo, Long userId) {
        return paymentDomainService.getUserPayment(orderId, paymentNo, userId);
    }
}
