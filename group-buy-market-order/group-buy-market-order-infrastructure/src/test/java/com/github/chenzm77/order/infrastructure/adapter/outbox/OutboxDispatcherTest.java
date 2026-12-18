package com.github.chenzm77.order.infrastructure.adapter.outbox;

import com.github.chenzm77.order.infrastructure.dao.po.MqOutboxPO;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.apache.rocketmq.spring.support.RocketMQHeaders;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * OutboxDispatcher 单测：
 * 5) Broker 发送成功 → 标记 SENT；
 * 6) Broker 发送失败 → 仍 PENDING、retryCount 增加；
 * 7) 扫描补发成功 → 使用原 messageId，最终 SENT；
 * 9) 延时按剩余 deadline 计算并映射 delayLevel，不把秒数当 delayLevel；
 * 10) messageId 出现在 KEYS / User Property。
 */
@ExtendWith(MockitoExtension.class)
class OutboxDispatcherTest {

    private static final ContextKey<String> SCHEDULER_TASK = ContextKey.named("outbox-test-scheduler-task");

    @Mock private RocketMQTemplate rocketMQTemplate;
    @Mock private OutboxRepository outboxRepository;
    private OutboxDispatcher dispatcher;

    @BeforeEach
    void setUp() throws Exception {
        dispatcher = new OutboxDispatcher();
        inject(dispatcher, "rocketMQTemplate", rocketMQTemplate);
        inject(dispatcher, "outboxRepository", outboxRepository);
    }

    private void inject(Object target, String fieldName, Object value) throws Exception {
        java.lang.reflect.Field f = OutboxDispatcher.class.getDeclaredField(fieldName);
        f.setAccessible(true);
        f.set(target, value);
    }

    private MqOutboxPO pendingPo(String messageId) {
        return MqOutboxPO.builder()
                .messageId(messageId).messageType("MarkOrderInventorySold")
                .topic("inventory-command-topic").tag("MarkOrderInventorySold")
                .sourceService("order").businessKey("10001").dedupKey("MarkOrderInventorySold:10001")
                .payloadJson("{\"orderId\":10001}").deliverAt(null)
                .status(OutboxStatus.PENDING).retryCount(0)
                .build();
    }

    @Test
    void unconfirmedSendRemainsPendingForRetry() {
        when(outboxRepository.findById("m1")).thenReturn(pendingPo("m1"));
        SendResult uncertain = new SendResult();
        uncertain.setSendStatus(org.apache.rocketmq.client.producer.SendStatus.FLUSH_DISK_TIMEOUT);
        when(rocketMQTemplate.syncSend(anyString(), any(Message.class), anyLong())).thenReturn(uncertain);

        dispatcher.dispatch("m1");

        verify(outboxRepository, never()).markSent(anyString());
        verify(outboxRepository).markRetry(eq("m1"), anyLong(), contains("FLUSH_DISK_TIMEOUT"));
    }

    @Test
    void dispatch_success_marksSent() {
        when(outboxRepository.findById("m1")).thenReturn(pendingPo("m1"));
        when(rocketMQTemplate.syncSend(anyString(), any(Message.class), anyLong()))
                .thenReturn(sent());

        dispatcher.dispatch("m1");

        verify(outboxRepository).markSent("m1");
        verify(outboxRepository, never()).markRetry(anyString(), anyLong(), any());
    }

    @Test
    void dispatch_success_keepsSameMessageIdAndSetsKeysHeader() {
        when(outboxRepository.findById("m1")).thenReturn(pendingPo("m1"));
        when(rocketMQTemplate.syncSend(anyString(), any(Message.class), anyLong()))
                .thenReturn(sent());

        dispatcher.dispatch("m1");

        ArgumentCaptor<Message> msgCaptor = ArgumentCaptor.forClass(Message.class);
        verify(rocketMQTemplate).syncSend(eq("inventory-command-topic:MarkOrderInventorySold"),
                msgCaptor.capture(), anyLong());
        Message<?> msg = msgCaptor.getValue();
        assertEquals("m1", msg.getHeaders().get(OutboxDispatcher.HEADER_MESSAGE_ID));
        assertEquals("order", msg.getHeaders().get(OutboxDispatcher.HEADER_SOURCE));
        assertEquals("10001", msg.getHeaders().get(OutboxDispatcher.HEADER_BUSINESS_KEY));
        assertFalse(msg.getHeaders().containsKey("schemaVersion"));
        assertEquals("m1", msg.getHeaders().get(RocketMQHeaders.KEYS));
        assertEquals("{\"orderId\":10001}", msg.getPayload());
    }

    @Test
    void dispatch_failure_marksRetryStaysPending() {
        when(outboxRepository.findById("m1")).thenReturn(pendingPo("m1"));
        when(rocketMQTemplate.syncSend(anyString(), any(Message.class), anyLong()))
                .thenThrow(new RuntimeException("broker down"));

        dispatcher.dispatch("m1");

        ArgumentCaptor<Long> retryCaptor = ArgumentCaptor.forClass(Long.class);
        verify(outboxRepository).markRetry(eq("m1"), retryCaptor.capture(), contains("broker down"));
        assertNotNull(retryCaptor.getValue());
        verify(outboxRepository, never()).markSent(anyString());
    }

    @Test
    void dispatch_delayed_mapsRemainingTimeToDelayLevel() {
        long now = System.currentTimeMillis() / 1000;
        MqOutboxPO po = pendingPo("m1");
        po.setDeliverAt(now + 900); // 15 分钟 → level 15（≤20m）
        when(outboxRepository.findById("m1")).thenReturn(po);
        when(rocketMQTemplate.syncSend(anyString(), any(Message.class), anyLong(), anyInt()))
                .thenReturn(sent());

        dispatcher.dispatch("m1");

        verify(rocketMQTemplate).syncSend(eq("inventory-command-topic:MarkOrderInventorySold"),
                any(Message.class), anyLong(), eq(15));
        verify(outboxRepository).markSent("m1");
    }

    @Test
    void dispatch_deliverAtInPast_sendsImmediately() {
        long now = System.currentTimeMillis() / 1000;
        MqOutboxPO po = pendingPo("m1");
        po.setDeliverAt(now - 100); // 已过期 → 立即发送，不带 delayLevel
        when(outboxRepository.findById("m1")).thenReturn(po);
        when(rocketMQTemplate.syncSend(anyString(), any(Message.class), anyLong()))
                .thenReturn(sent());

        dispatcher.dispatch("m1");

        verify(rocketMQTemplate).syncSend(eq("inventory-command-topic:MarkOrderInventorySold"),
                any(Message.class), anyLong());
        verify(rocketMQTemplate, never()).syncSend(anyString(), any(Message.class), anyLong(), anyInt());
        verify(outboxRepository).markSent("m1");
    }

    @Test
    void dispatch_notFoundOrAlreadySent_skips() {
        when(outboxRepository.findById("m1")).thenReturn(null);
        dispatcher.dispatch("m1");
        verify(rocketMQTemplate, never()).syncSend(anyString(), any(Message.class), anyLong());

        MqOutboxPO sent = pendingPo("m2");
        sent.setStatus(OutboxStatus.SENT);
        when(outboxRepository.findById("m2")).thenReturn(sent);
        dispatcher.dispatch("m2");
        verify(rocketMQTemplate, never()).syncSend(anyString(), any(Message.class), anyLong());
    }

    @Test
    void dispatchDue_scansPendingAndUsesOriginalMessageId() {
        MqOutboxPO po = pendingPo("m1");
        po.setDeliverAt(null);
        when(outboxRepository.findPendingForDispatch(anyLong(), eq(100)))
                .thenReturn(Arrays.asList(po));
        when(outboxRepository.findById("m1")).thenReturn(po);
        when(rocketMQTemplate.syncSend(anyString(), any(Message.class), anyLong()))
                .thenReturn(sent());

        int count = dispatcher.dispatchDue(100);

        assertEquals(1, count);
        verify(outboxRepository).markSent("m1");
    }

    @Test
    void dispatch_deliverAtTooFar_defersWithoutSend() {
        long now = System.currentTimeMillis() / 1000;
        MqOutboxPO po = pendingPo("m1");
        po.setDeliverAt(now + 3 * 3600); // 3h 超过 2h 上限 → 延后，不发送
        when(outboxRepository.findById("m1")).thenReturn(po);

        dispatcher.dispatch("m1");

        verify(rocketMQTemplate, never()).syncSend(anyString(), any(Message.class), anyLong());
        verify(outboxRepository).markRetry(eq("m1"), anyLong(), contains("exceeds max delay"));
    }

    @Test
    void dispatchDue_restoresEachMessagesParentAndThenReturnsToSchedulerContext() {
        MqOutboxPO first = pendingPo("m1");
        first.setTraceParent("00-11111111111111111111111111111111-1111111111111111-01");
        first.setTraceState("vendor=first");
        MqOutboxPO second = pendingPo("m2");
        second.setTraceParent("00-22222222222222222222222222222222-2222222222222222-00");
        List<SpanContext> seen = new ArrayList<>();
        when(outboxRepository.findPendingForDispatch(anyLong(), eq(100))).thenReturn(List.of(first, second));
        when(outboxRepository.findById("m1")).thenReturn(first);
        when(outboxRepository.findById("m2")).thenReturn(second);
        when(rocketMQTemplate.syncSend(anyString(), any(Message.class), anyLong())).thenAnswer(call -> {
            // 模拟 Agent 在发送入口读取当前父上下文，不在单测里伪造 Producer Span。
            seen.add(Span.current().getSpanContext());
            return sent();
        });
        Context scheduler = schedulerContext();
        try (Scope scope = scheduler.makeCurrent()) {
            assertEquals(2, dispatcher.dispatchDue(100));
            assertSchedulerContext(scheduler);
        }
        assertEquals("11111111111111111111111111111111", seen.get(0).getTraceId());
        assertEquals("1111111111111111", seen.get(0).getSpanId());
        assertEquals("first", seen.get(0).getTraceState().get("vendor"));
        assertTrue(seen.get(0).isSampled());
        assertEquals("22222222222222222222222222222222", seen.get(1).getTraceId());
        assertEquals("2222222222222222", seen.get(1).getSpanId());
        assertFalse(seen.get(1).isSampled());
    }

    @Test
    void dispatch_failureAndRetry_keepOriginContextAndRestoreCaller() {
        MqOutboxPO po = pendingPo("m1");
        String traceParent = "00-11111111111111111111111111111111-1111111111111111-01";
        po.setTraceParent(traceParent);
        when(outboxRepository.findById("m1")).thenReturn(po);
        List<String> seen = new ArrayList<>();
        when(rocketMQTemplate.syncSend(anyString(), any(Message.class), anyLong())).thenAnswer(call -> {
            seen.add(Span.current().getSpanContext().getTraceId());
            if (seen.size() == 1) throw new RuntimeException("broker down");
            return sent();
        });
        doAnswer(call -> {
            // 失败处理也在消息上下文里，相关日志可关联回原 Trace。
            assertEquals("11111111111111111111111111111111", Span.current().getSpanContext().getTraceId());
            return 1;
        }).when(outboxRepository).markRetry(eq("m1"), anyLong(), contains("broker down"));

        Context scheduler = schedulerContext();
        try (Scope scope = scheduler.makeCurrent()) {
            dispatcher.dispatch("m1");
            assertSchedulerContext(scheduler);
            dispatcher.dispatch("m1");
            assertSchedulerContext(scheduler);
        }
        assertEquals(List.of("11111111111111111111111111111111", "11111111111111111111111111111111"), seen);
        assertEquals(traceParent, po.getTraceParent());
        verify(outboxRepository).markSent("m1");
    }

    @Test
    void dispatch_missingOrMalformedContext_doesNotInheritSchedulerOrPreviousMessage() {
        MqOutboxPO valid = pendingPo("m1");
        valid.setTraceParent("00-11111111111111111111111111111111-1111111111111111-01");
        MqOutboxPO missing = pendingPo("m2");
        MqOutboxPO invalid = pendingPo("m3");
        invalid.setTraceParent("not-a-traceparent");
        when(outboxRepository.findById("m1")).thenReturn(valid);
        when(outboxRepository.findById("m2")).thenReturn(missing);
        when(outboxRepository.findById("m3")).thenReturn(invalid);
        List<Boolean> validity = new ArrayList<>();
        when(rocketMQTemplate.syncSend(anyString(), any(Message.class), anyLong())).thenAnswer(call -> {
            validity.add(Span.current().getSpanContext().isValid());
            return sent();
        });
        Context scheduler = schedulerContext();
        try (Scope scope = scheduler.makeCurrent()) {
            dispatcher.dispatch("m1");
            dispatcher.dispatch("m2");
            dispatcher.dispatch("m3");
            assertSchedulerContext(scheduler);
        }
        assertEquals(List.of(true, false, false), validity);
        verify(outboxRepository).markSent("m1");
        verify(outboxRepository).markSent("m2");
        verify(outboxRepository).markSent("m3");
    }

    @Test
    void dispatch_delayed_restoresContextBeforeDelayedSend() {
        MqOutboxPO po = pendingPo("m1");
        po.setTraceParent("00-11111111111111111111111111111111-1111111111111111-01");
        po.setDeliverAt(System.currentTimeMillis() / 1000 + 900);
        when(outboxRepository.findById("m1")).thenReturn(po);
        when(rocketMQTemplate.syncSend(anyString(), any(Message.class), anyLong(), eq(15))).thenAnswer(call -> {
            assertEquals("11111111111111111111111111111111", Span.current().getSpanContext().getTraceId());
            return sent();
        });
        Context scheduler = schedulerContext();
        try (Scope scope = scheduler.makeCurrent()) {
            dispatcher.dispatch("m1");
            assertSchedulerContext(scheduler);
        }
        verify(outboxRepository).markSent("m1");
    }

    private Context schedulerContext() {
        return Context.root().with(Span.wrap(SpanContext.create(
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "aaaaaaaaaaaaaaaa",
                TraceFlags.getSampled(), TraceState.getDefault()))).with(SCHEDULER_TASK, "dispatch-scan");
    }

    private void assertSchedulerContext(Context expected) {
        // Agent 会桥接、包装 Context；检查恢复后的语义，不依赖 Java 对象引用相同。
        SpanContext expectedSpan = Span.fromContext(expected).getSpanContext();
        SpanContext actualSpan = Span.current().getSpanContext();
        assertEquals(expectedSpan.getTraceId(), actualSpan.getTraceId());
        assertEquals(expectedSpan.getSpanId(), actualSpan.getSpanId());
        assertEquals(expectedSpan.getTraceFlags(), actualSpan.getTraceFlags());
        assertEquals("dispatch-scan", Context.current().get(SCHEDULER_TASK));
    }

    private static SendResult sent() {
        SendResult result = new SendResult();
        result.setSendStatus(org.apache.rocketmq.client.producer.SendStatus.SEND_OK);
        return result;
    }
}
