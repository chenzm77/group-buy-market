package com.github.chenzm77.groupbuy.app.acl;

public interface OrderPaymentReviewProvider {
    enum Status { PAID, SETTLED, UNKNOWN }

    record Review(Status status, Long paidAt) {}

    Review review(Long orderId, Long teamId);
}
