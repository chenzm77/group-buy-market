package com.github.chenzm77.order.infrastructure.adapter.outbox;

/** mq_outbox 状态：只保留 PENDING/SENT，不增加复杂状态机 */
public final class OutboxStatus {
    private OutboxStatus() {
    }

    public static final String PENDING = "PENDING";
    public static final String SENT = "SENT";
}