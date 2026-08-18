package com.github.chenzm77.order.infrastructure.adapter.outbox;

import com.github.chenzm77.order.infrastructure.dao.po.MqOutboxPO;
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
                .messageId(messageId).messageType("ConfirmInventory").schemaVersion(1)
                .topic("inventory.command.topic").tag("ConfirmInventory")
                .sourceService("order").businessKey("10001").dedupKey("ConfirmInventory:10001")
                .payloadJson("{\"orderId\":10001}").deliverAt(null)
                .status(OutboxStatus.PENDING).retryCount(0)
                .build();
    }

    @Test
    void dispatch_success_marksSent() {
        when(outboxRepository.findById("m1")).thenReturn(pendingPo("m1"));
        when(rocketMQTemplate.syncSend(anyString(), any(Message.class), anyLong()))
                .thenReturn(mock(SendResult.class));

        dispatcher.dispatch("m1");

        verify(outboxRepository).markSent("m1");
        verify(outboxRepository, never()).markRetry(anyString(), anyLong(), any());
    }

    @Test
    void dispatch_success_keepsSameMessageIdAndSetsKeysHeader() {
        when(outboxRepository.findById("m1")).thenReturn(pendingPo("m1"));
        when(rocketMQTemplate.syncSend(anyString(), any(Message.class), anyLong()))
                .thenReturn(mock(SendResult.class));

        dispatcher.dispatch("m1");

        ArgumentCaptor<Message> msgCaptor = ArgumentCaptor.forClass(Message.class);
        verify(rocketMQTemplate).syncSend(eq("inventory.command.topic:ConfirmInventory"),
                msgCaptor.capture(), anyLong());
        Message<?> msg = msgCaptor.getValue();
        assertEquals("m1", msg.getHeaders().get(OutboxDispatcher.HEADER_MESSAGE_ID));
        assertEquals("order", msg.getHeaders().get(OutboxDispatcher.HEADER_SOURCE));
        assertEquals("10001", msg.getHeaders().get(OutboxDispatcher.HEADER_BUSINESS_KEY));
        assertEquals(1, msg.getHeaders().get(OutboxDispatcher.HEADER_SCHEMA_VERSION));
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
                .thenReturn(mock(SendResult.class));

        dispatcher.dispatch("m1");

        verify(rocketMQTemplate).syncSend(eq("inventory.command.topic:ConfirmInventory"),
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
                .thenReturn(mock(SendResult.class));

        dispatcher.dispatch("m1");

        verify(rocketMQTemplate).syncSend(eq("inventory.command.topic:ConfirmInventory"),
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
                .thenReturn(mock(SendResult.class));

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
}
