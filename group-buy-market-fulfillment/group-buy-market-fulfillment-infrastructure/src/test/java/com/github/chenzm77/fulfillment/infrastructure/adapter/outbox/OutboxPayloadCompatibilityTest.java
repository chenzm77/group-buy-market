package com.github.chenzm77.fulfillment.infrastructure.adapter.outbox;

import com.alibaba.fastjson.JSON;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.chenzm77.fulfillment.app.integration.outbound.event.FulfillmentShippedEvent;
import com.github.chenzm77.fulfillment.app.integration.outbound.event.FulfillmentArrivedEvent;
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
                new FulfillmentShippedEvent(101L, "company", "L1"),
                new FulfillmentArrivedEvent(101L));
    }
}
