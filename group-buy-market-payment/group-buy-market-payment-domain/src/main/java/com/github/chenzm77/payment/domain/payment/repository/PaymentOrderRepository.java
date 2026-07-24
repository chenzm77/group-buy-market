package com.github.chenzm77.payment.domain.payment.repository;

import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;

public interface PaymentOrderRepository {

    PaymentOrder findByOrderId(Long orderId);

    PaymentOrder findByPaymentNo(String paymentNo);

    void save(PaymentOrder paymentOrder);

    void update(PaymentOrder paymentOrder);

    int casUpdateStatus(Long id, String fromStatus, String toStatus);
}
