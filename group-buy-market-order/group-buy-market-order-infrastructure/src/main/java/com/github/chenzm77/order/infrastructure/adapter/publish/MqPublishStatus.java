package com.github.chenzm77.order.infrastructure.adapter.publish;

/** mq_publish_record 状态机：INIT → SENT → CONFIRMED；失败 FAILED；INIT/FAILED 可被扫描器重发 */
public final class MqPublishStatus {
    public static final String INIT = "INIT";
    public static final String SENT = "SENT";
    public static final String CONFIRMED = "CONFIRMED";
    public static final String FAILED = "FAILED";

    private MqPublishStatus() {
    }
}
