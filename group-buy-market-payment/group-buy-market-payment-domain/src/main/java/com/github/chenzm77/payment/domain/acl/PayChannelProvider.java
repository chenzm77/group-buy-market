package com.github.chenzm77.payment.domain.acl;

import java.util.Map;

public interface PayChannelProvider {

    PagePayResult pagePay(String paymentNo, Long amountFen, String subject, String body, long deadlineAt);

    NotifyVerifyResult verifyNotify(Map<String, String> params);

    RefundResult refund(String paymentNo, String channelOrderNo, Long amountFen, String refundNo, String refundReason);

    class PagePayResult {
        private final String payForm;
        private final String payUrl;
        private final String rawResponse;

        public PagePayResult(String payForm, String payUrl, String rawResponse) {
            this.payForm = payForm;
            this.payUrl = payUrl;
            this.rawResponse = rawResponse;
        }

        public String getPayForm() { return payForm; }
        public String getPayUrl() { return payUrl; }
        public String getRawResponse() { return rawResponse; }
    }

    class NotifyVerifyResult {
        private final boolean success;
        private final String paymentNo;
        private final String channelOrderNo;
        private final String tradeStatus;
        private final String totalAmountYuan;
        private final Long paidAt;
        private final String rawResponse;

        public NotifyVerifyResult(boolean success, String paymentNo, String channelOrderNo,
                                  String tradeStatus, String totalAmountYuan, String rawResponse) {
            this(success, paymentNo, channelOrderNo, tradeStatus, totalAmountYuan, rawResponse, null);
        }

        public NotifyVerifyResult(boolean success, String paymentNo, String channelOrderNo, String tradeStatus,
                                  String totalAmountYuan, String rawResponse, Long paidAt) {
            this.success = success;
            this.paidAt = paidAt;
            this.paymentNo = paymentNo;
            this.channelOrderNo = channelOrderNo;
            this.tradeStatus = tradeStatus;
            this.totalAmountYuan = totalAmountYuan;
            this.rawResponse = rawResponse;
        }

        public boolean isSuccess() { return success; }
        public String getPaymentNo() { return paymentNo; }
        public String getChannelOrderNo() { return channelOrderNo; }
        public String getTradeStatus() { return tradeStatus; }
        public Long getPaidAt() { return paidAt; }
        public String getTotalAmountYuan() { return totalAmountYuan; }
        public String getRawResponse() { return rawResponse; }
    }

    class RefundResult {
        private final boolean success;
        private final String rawResponse;

        public RefundResult(boolean success, String rawResponse) {
            this.success = success;
            this.rawResponse = rawResponse;
        }

        public boolean isSuccess() { return success; }
        public String getRawResponse() { return rawResponse; }
    }
}
