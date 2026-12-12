package com.github.chenzm77.order.infrastructure.adapter.outbox;

import com.alibaba.fastjson.JSON;
import com.github.chenzm77.order.infrastructure.dao.po.MqOutboxPO;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * OutboxMessagePublisher 单测：
 * 1) 无事务时 INSERT PENDING 后立即派发；
 * 2) 有事务时仅注册 afterCommit，提交后才派发；
 * 3) dedup_key 唯一键冲突按幂等跳过，不重复派发；
 * 4) 其他 INSERT 失败必须向外抛，禁止 best-effort。
 */
@ExtendWith(MockitoExtension.class)
class OutboxWriterTest {

    @Mock private OutboxRepository outboxRepository;
    @Mock private OutboxDispatcher outboxDispatcher;
    private OutboxWriter publisher;

    @BeforeEach
    void setUp() throws Exception {
        publisher = new OutboxWriter();
        inject(publisher, "outboxRepository", outboxRepository);
        inject(publisher, "outboxDispatcher", outboxDispatcher);
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private void inject(Object target, String fieldName, Object value) throws Exception {
        java.lang.reflect.Field f = OutboxWriter.class.getDeclaredField(fieldName);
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
    void publish_noTransaction_insertsPendingAndDispatchesImmediately() {
        String messageId = publisher.publish("inventory.command.topic", "MarkOrderInventorySold",
                payload(), "10001", "MarkOrderInventorySold:10001", null);

        assertNotNull(messageId);
        ArgumentCaptor<MqOutboxPO> poCaptor = ArgumentCaptor.forClass(MqOutboxPO.class);
        verify(outboxRepository).insert(poCaptor.capture());
        MqOutboxPO po = poCaptor.getValue();
        assertEquals(OutboxStatus.PENDING, po.getStatus());
        assertEquals("MarkOrderInventorySold", po.getTag());
        assertEquals("MarkOrderInventorySold", po.getMessageType());
        assertEquals(OutboxWriter.SOURCE_SERVICE, po.getSourceService());
        assertEquals("10001", po.getBusinessKey());
        assertEquals("MarkOrderInventorySold:10001", po.getDedupKey());
        assertNull(po.getDeliverAt());
        assertNotNull(po.getPayloadJson());
        verify(outboxDispatcher).dispatchAsync(messageId);
    }

    @Test
    void publishDelay_setsDeliverAt() {
        long deliverAt = System.currentTimeMillis() / 1000 + 900;
        String messageId = publisher.publishDelay("order.command.topic", "CancelUnpaidOrder",
                payload(), "10001", "CancelUnpaidOrder:10001:123", null, deliverAt);

        assertNotNull(messageId);
        ArgumentCaptor<MqOutboxPO> poCaptor = ArgumentCaptor.forClass(MqOutboxPO.class);
        verify(outboxRepository).insert(poCaptor.capture());
        assertEquals(Long.valueOf(deliverAt), poCaptor.getValue().getDeliverAt());
    }

    @Test
    void publish_withTransaction_defersDispatchToAfterCommit() {
        TransactionSynchronizationManager.initSynchronization();
        try {
            String messageId = publisher.publish("inventory.command.topic", "MarkOrderInventorySold",
                    payload(), "10001", "MarkOrderInventorySold:10001", null);

            // 提交前不得派发
            verify(outboxDispatcher, never()).dispatchAsync(anyString());
            assertNotNull(messageId);

            // 模拟事务提交：afterCommit 触发派发
            for (TransactionSynchronization s : TransactionSynchronizationManager.getSynchronizations()) {
                s.afterCommit();
            }
            for (TransactionSynchronization s : TransactionSynchronizationManager.getSynchronizations()) {
                s.afterCompletion(TransactionSynchronization.STATUS_COMMITTED);
            }
            verify(outboxDispatcher).dispatchAsync(messageId);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void publish_duplicateDedupKey_idempotentSkipNoDispatch() {
        doThrow(new DuplicateKeyException("dup key"))
                .when(outboxRepository).insert(any(MqOutboxPO.class));

        String messageId = publisher.publish("inventory.command.topic", "MarkOrderInventorySold",
                payload(), "10001", "MarkOrderInventorySold:10001", null);

        assertNull(messageId);
        verify(outboxDispatcher, never()).dispatchAsync(anyString());
    }

    @Test
    void publish_insertFailure_propagates() {
        doThrow(new RuntimeException("db down")).when(outboxRepository).insert(any(MqOutboxPO.class));

        assertThrows(RuntimeException.class, () -> publisher.publish(
                "inventory.command.topic", "MarkOrderInventorySold", payload(), "10001", null, null));
        verify(outboxDispatcher, never()).dispatchAsync(anyString());
    }

    @Test
    void publish_persistsOriginTraceContextBeforeCommit_withoutAddingItToPayload() {
        SpanContext origin = SpanContext.create("12345678901234567890123456789012", "1234567890123456",
                TraceFlags.getSampled(), TraceState.builder().put("vendor", "value").build());
        Context context = Context.root().with(Span.wrap(origin));
        context = Baggage.builder().put("private-data", "not-for-outbox").build().storeInContext(context);
        TransactionSynchronizationManager.initSynchronization();

        String messageId;
        try (Scope scope = context.makeCurrent()) {
            messageId = publisher.publish("inventory.command.topic", "MarkOrderInventorySold",
                    payload(), "10001", "MarkOrderInventorySold:10001", "10001");
        }

        ArgumentCaptor<MqOutboxPO> captor = ArgumentCaptor.forClass(MqOutboxPO.class);
        verify(outboxRepository).insert(captor.capture());
        MqOutboxPO po = captor.getValue();
        assertEquals("00-12345678901234567890123456789012-1234567890123456-01", po.getTraceParent());
        assertEquals("vendor=value", po.getTraceState());
        assertEquals("10001", po.getShardingKey());
        assertEquals(JSON.toJSONString(payload()), po.getPayloadJson());
        assertFalse(po.toString().contains("not-for-outbox"));
        verifyNoInteractions(outboxDispatcher);

        // 原上下文已经退出，提交后的发送仍只能使用表内捕获的上下文。
        TransactionSynchronizationManager.getSynchronizations().getFirst().afterCommit();
        verify(outboxDispatcher).dispatchAsync(messageId);
        assertEquals("00-12345678901234567890123456789012-1234567890123456-01", po.getTraceParent());
    }

    @Test
    void publishDelay_preservesUnsampledContext() {
        SpanContext origin = SpanContext.create("12345678901234567890123456789012", "1234567890123456",
                TraceFlags.getDefault(), TraceState.getDefault());
        try (Scope scope = Context.root().with(Span.wrap(origin)).makeCurrent()) {
            publisher.publishDelay("order.command.topic", "CancelUnpaidOrder", payload(),
                    "10001", "CancelUnpaidOrder:10001", null, 9999999999L);
        }
        ArgumentCaptor<MqOutboxPO> captor = ArgumentCaptor.forClass(MqOutboxPO.class);
        verify(outboxRepository).insert(captor.capture());
        assertEquals("00-12345678901234567890123456789012-1234567890123456-00", captor.getValue().getTraceParent());
        assertNull(captor.getValue().getTraceState());
    }

    @Test
    void publish_withoutTrace_stillPersistsAndDispatches() {
        try (Scope scope = Context.root().makeCurrent()) {
            String messageId = publisher.publish("inventory.command.topic", "MarkOrderInventorySold",
                    payload(), "10001", null, null);
            verify(outboxDispatcher).dispatchAsync(messageId);
        }
        ArgumentCaptor<MqOutboxPO> captor = ArgumentCaptor.forClass(MqOutboxPO.class);
        verify(outboxRepository).insert(captor.capture());
        assertNull(captor.getValue().getTraceParent());
        assertNull(captor.getValue().getTraceState());
    }

}
