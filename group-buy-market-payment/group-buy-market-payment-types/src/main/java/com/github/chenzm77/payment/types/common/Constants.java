package com.github.chenzm77.payment.types.common;

public class Constants {

    public static class MqTopic {
        public static final String PAYMENT_EVENT = "payment.event.topic";
        public static final String PAYMENT_COMMAND = "payment.command.topic";
    }

    public static class MqTag {
        public static final String PAYMENT_REFUND_FAILED = "PaymentRefundFailed";
        // payment.event.topic
        public static final String PAYMENT_SUCCEEDED = "PaymentSucceeded";
        public static final String PAYMENT_REFUNDED = "PaymentRefunded";
        // payment.command.topic
        public static final String CLOSE_PAYMENT = "ClosePayment";
        public static final String REFUND_PAYMENT = "RefundPayment";
    }

    public static class PaymentChannel {
        public static final String ALIPAY = "ALIPAY";
    }

    public static class PaymentStatus {
        public static final String INIT = "INIT";
        public static final String CLOSING = "CLOSING";
        public static final String REFUND_REVIEW = "REFUND_REVIEW";
        public static final String PAYING = "PAYING";
        public static final String SUCCESS = "SUCCESS";
        public static final String FAILED = "FAILED";
        public static final String CLOSED = "CLOSED";
        public static final String REFUNDING = "REFUNDING";
        public static final String REFUND_FAILED = "REFUND_FAILED";
        public static final String REFUNDED = "REFUNDED";
    }

    public static class TradeStatus {
        public static final String TRADE_SUCCESS = "TRADE_SUCCESS";
        public static final String TRADE_FINISHED = "TRADE_FINISHED";
    }
}
