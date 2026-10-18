package com.github.chenzm77.refund.infrastructure.adapter.outbox;

import com.alibaba.fastjson.JSON;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.chenzm77.refund.app.integration.outbound.event.RefundAppliedEvent;
import com.github.chenzm77.refund.app.integration.outbound.event.RefundApprovedEvent;
import com.github.chenzm77.refund.app.integration.outbound.event.RefundRejectedEvent;
import com.github.chenzm77.refund.app.integration.outbound.event.RefundSucceededEvent;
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
                new RefundAppliedEvent(1L, "R1", 101L, 9L),
                new RefundApprovedEvent(1L, "R1", 101L, 9L, 8L),
                new RefundRejectedEvent(1L, "R1", 101L, 9L, "reason"),
                new RefundSucceededEvent(1L, "R1", 101L, 9L),
                new RefundPaymentCommand("R1", 101L, "reason"));
    }
}
