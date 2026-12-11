package com.github.chenzm77.order.app.acl;

public interface PaymentDecisionProvider {
    enum Status { PAID, UNPAID, UNKNOWN }

    record Decision(Status status, String paymentNo, Long amount, String channel, Long paidAt) {}

    Decision query(Long orderId, long deadlineAt);
}
