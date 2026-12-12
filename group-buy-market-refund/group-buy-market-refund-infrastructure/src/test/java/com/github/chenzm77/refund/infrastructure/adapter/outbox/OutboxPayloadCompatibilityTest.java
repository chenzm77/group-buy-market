package com.github.chenzm77.refund.infrastructure.adapter.outbox;

import com.alibaba.fastjson.JSON;
import com.github.chenzm77.refund.app.integration.outbound.event.RefundStatusChangedEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.chenzm77.refund.app.integration.outbound.command.RefundPaymentCommand;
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
                new RefundStatusChangedEvent(1L, "R1", 101L, 9L, 900L, "RETURN_AND_REFUND", "REFUNDING", 3L,
                        false, "reason", 1786000000000L),
                new RefundPaymentCommand("R1", "AFTER_SALES", 101L, 900L, "reason", 2L, 1786000000000L));
    }
}
