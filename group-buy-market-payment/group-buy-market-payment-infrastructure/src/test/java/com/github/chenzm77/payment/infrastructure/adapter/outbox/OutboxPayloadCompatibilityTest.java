package com.github.chenzm77.payment.infrastructure.adapter.outbox;

import com.alibaba.fastjson.JSON;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.chenzm77.payment.app.integration.outbound.event.PaymentSucceededEvent;
import com.github.chenzm77.payment.app.integration.outbound.event.PaymentRefundedEvent;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Outbox 预序列化后的 Body 与原 Spring/Jackson 对象发送保持同一 JSON 结构。 */
class OutboxPayloadCompatibilityTest {
    @ParameterizedTest
    @MethodSource("messages")
    void persistedPayloadKeepsExistingJsonContract(Object payload) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        assertEquals(mapper.readTree(mapper.writeValueAsString(payload)), mapper.readTree(JSON.toJSONString(payload)));
    }

    private static Stream<Object> messages() {
        return Stream.of(
                new PaymentSucceededEvent(101L, "P1", 900L, "ALIPAY", 1786000000000L),
                new PaymentRefundedEvent("R1", "ORDER", 101L, "P1", 900L, 1786000000000L));
    }
}
