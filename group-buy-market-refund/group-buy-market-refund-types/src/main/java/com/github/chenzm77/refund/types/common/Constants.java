package com.github.chenzm77.refund.types.common;

public class Constants {

    public static class RefundStatus {
        public static final String APPLIED = "APPLIED";
        public static final String APPROVED = "APPROVED";
        public static final String REJECTED = "REJECTED";
        public static final String RETURN_SHIPPED = "RETURN_SHIPPED";
        public static final String REFUNDING = "REFUNDING";
        public static final String SUCCESS = "SUCCESS";
        public static final String FAILED = "FAILED";
    }

    public static class MqTopic {
        public static final String REFUND_EVENT = "refund.event.topic";
        public static final String PAYMENT_COMMAND = "payment.command.topic";
        public static final String PAYMENT_EVENT = "payment.event.topic";
    }
}
