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
        public static final String REFUND_COMMAND = "refund.command.topic";
    }

    public static class MqTag {
        // refund.event.topic
        public static final String REFUND_APPLIED = "RefundApplied";
        public static final String REFUND_APPROVED = "RefundApproved";
        public static final String REFUND_REJECTED = "RefundRejected";
        public static final String REFUND_SUCCEEDED = "RefundSucceeded";
        // payment.command.topic
        public static final String REFUND_PAYMENT = "RefundPayment";
        // payment.event.topic
        public static final String PAYMENT_REFUNDED = "PaymentRefunded";
        // refund.command.topic
        public static final String CREATE_SYSTEM_REFUND = "CreateSystemRefund";
    }

    /** 系统退款审批人 ID（拼团失败等系统触发） */
    public static final Long SYSTEM_USER_ID = 0L;
}
