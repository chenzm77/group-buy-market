package com.github.chenzm77.payment.app.acl;

import java.util.Map;

public interface PayChannelProvider {
    record PaymentPage(String payForm, String payUrl) {}

    enum TradeStatus { PAID, WAITING, CLOSED, NOT_FOUND, UNKNOWN }

    record TradeResult(TradeStatus status, String paymentNo, String channelOrderNo,
                       Long amount, Long paidAt, String evidence) {}

    enum RefundStatus { SUCCEEDED, NOT_FOUND, UNKNOWN, REJECTED }

    record RefundResult(RefundStatus status, Long amount, Long refundedAt, String evidence) {}

    PaymentPage pagePay(String paymentNo, long amount, String subject, long deadlineAt);

    TradeResult verifyNotify(Map<String, String> params);

    TradeResult queryTrade(String paymentNo);

    void closeTrade(String paymentNo);

    RefundResult refund(String paymentNo, long amount, String refundNo, String reason);

    RefundResult queryRefund(String paymentNo, String refundNo);
}
