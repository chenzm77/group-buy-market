package com.github.chenzm77.order.infrastructure.adapter.publish;

import com.github.chenzm77.order.infrastructure.dao.po.MqPublishRecordPO;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 阶段 6：可靠发布（mq_publish_record 账本）单测 */
@ExtendWith(MockitoExtension.class)
class ReliableMessagePublisherTest {

    @Mock private RocketMQTemplate rocketMQTemplate;
    @Mock private MqPublishRecordStore store;
    private ReliableMessagePublisher publisher;

    @BeforeEach
    void setUp() throws Exception {
        publisher = new ReliableMessagePublisher();
        inject(publisher, "rocketMQTemplate", rocketMQTemplate);
        inject(publisher, "store", store);
    }

    private void inject(Object target, String fieldName, Object value) throws Exception {
        java.lang.reflect.Field f = ReliableMessagePublisher.class.getDeclaredField(fieldName);
        f.setAccessible(true);
        f.set(target, value);
    }

    private Map<String, Object> payload() {
        Map<String, Object> m = new HashMap<>();
        m.put("orderId", 10001L);
        m.put("quantity", 2);
        return m;
    }

    @Test
    void publish_success_recordsInitThenConfirms() {
        publisher.publish("order.event.topic", "OrderReadyToShip", payload(), null);

        verify(store).insertInit(anyString(), eq("OrderReadyToShip"), eq("order.event.topic"),
                eq("OrderReadyToShip"), isNull(), anyString());
        verify(rocketMQTemplate).convertAndSend(eq("order.event.topic:OrderReadyToShip"), any(Object.class));
        verify(store).markConfirmed(anyString());
        verify(store, never()).markFailed(anyString(), anyString());
    }

    @Test
    void publish_failure_marksFailedAndRethrows() {
        doThrow(new RuntimeException("mq down"))
                .when(rocketMQTemplate).convertAndSend(anyString(), any(Object.class));

        assertThrows(RuntimeException.class,
                () -> publisher.publish("order.event.topic", "OrderReadyToShip", payload(), null));

        verify(store).markFailed(anyString(), eq("mq down"));
        verify(store, never()).markConfirmed(anyString());
    }

    @Test
    void publish_recordInsertFailure_doesNotBlockSend() {
        doThrow(new RuntimeException("db down"))
                .when(store).insertInit(anyString(), anyString(), anyString(), anyString(), any(), anyString());

        assertDoesNotThrow(() -> publisher.publish("order.event.topic", "OrderReadyToShip", payload(), null));
        verify(rocketMQTemplate).convertAndSend(eq("order.event.topic:OrderReadyToShip"), any(Object.class));
    }

    @Test
    void republish_resendsAndConfirms() {
        MqPublishRecordPO record = MqPublishRecordPO.builder()
                .messageId("m1").topic("order.event.topic").tag("OrderReadyToShip")
                .payloadJson("{\"orderId\":10001,\"quantity\":2}").build();

        publisher.republish(record);

        verify(rocketMQTemplate).convertAndSend(eq("order.event.topic:OrderReadyToShip"), any(Object.class));
        verify(store).markConfirmed("m1");
    }
}
