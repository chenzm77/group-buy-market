package com.github.chenzm77.payment.domain.service;

import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;

public interface PaymentDomainService {

    PaymentOrder getByOrderId(Long orderId);

    PaymentOrder getByPaymentNo(String paymentNo);

    PaymentOrder save(PaymentOrder paymentOrder);

    PaymentOrder markPaying(Long paymentId, String payForm, String payUrl, String rawResponse);

    PaymentOrder handlePaySuccess(String paymentNo, String channelOrderNo, String rawResponse);

    PaymentOrder markRefunding(String refundNo, Long orderId);

    PaymentOrder markRefunded(Long paymentId, String rawResponse);
}
