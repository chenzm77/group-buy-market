package com.github.chenzm77.order.app.port;

/** orderId 分配端口：Try 前生成稳定 orderId，重试不换 */
public interface OrderIdGenerator {

    Long allocate(String requestId);
}
