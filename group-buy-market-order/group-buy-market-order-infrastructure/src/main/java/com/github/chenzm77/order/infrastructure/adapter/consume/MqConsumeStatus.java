package com.github.chenzm77.order.infrastructure.adapter.consume;

/** mq_consume_log 状态机：RECEIVED → PROCESSING → SUCCESS / RETRYABLE_FAILED / DEAD */
public final class MqConsumeStatus {
    public static final String RECEIVED = "RECEIVED";
    public static final String PROCESSING = "PROCESSING";
    public static final String SUCCESS = "SUCCESS";
    public static final String RETRYABLE_FAILED = "RETRYABLE_FAILED";
    public static final String DEAD = "DEAD";

    private MqConsumeStatus() {
    }
}
