package com.github.chenzm77.order.infrastructure.adapter.consume;

import com.github.chenzm77.order.infrastructure.dao.po.MqConsumeLogPO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** 阶段 6：mq_consume_log 消费幂等守卫单测 */
@ExtendWith(MockitoExtension.class)
class MqConsumeGuardTest {

    @Mock private MqConsumeLogStore store;
    private MqConsumeGuard guard;

    @BeforeEach
    void setUp() throws Exception {
        guard = new MqConsumeGuard();
        java.lang.reflect.Field f = MqConsumeGuard.class.getDeclaredField("store");
        f.setAccessible(true);
        f.set(guard, store);
    }

    private MqConsumeLogPO log(String status) {
        return MqConsumeLogPO.builder().id(1L).consumerGroup("g").messageId("m1")
                .consumeStatus(status).build();
    }

    @Test
    void firstConsume_insertsAndProcesses() {
        when(store.findByGroupAndMessageId("g", "m1")).thenReturn(null);
        when(store.insertReceived("g", "m1", "T")).thenReturn(1);

        assertTrue(guard.tryConsume("g", "m1", "T"));
        verify(store).insertReceived("g", "m1", "T");
    }

    @Test
    void alreadySuccess_skip() {
        when(store.findByGroupAndMessageId("g", "m1")).thenReturn(log(MqConsumeStatus.SUCCESS));

        assertFalse(guard.tryConsume("g", "m1", "T"));
        verify(store, never()).insertReceived(anyString(), anyString(), anyString());
    }

    @Test
    void notSuccess_continue() {
        when(store.findByGroupAndMessageId("g", "m1")).thenReturn(log(MqConsumeStatus.RECEIVED));

        assertTrue(guard.tryConsume("g", "m1", "T"));
    }

    @Test
    void concurrentInsert_winnerSuccess_skip() {
        // 首次查不到 → 插入冲突（唯一键）→ 重查发现对方已 SUCCESS → 跳过
        when(store.findByGroupAndMessageId("g", "m1")).thenReturn(null, log(MqConsumeStatus.SUCCESS));
        when(store.insertReceived("g", "m1", "T")).thenReturn(0);

        assertFalse(guard.tryConsume("g", "m1", "T"));
    }

    @Test
    void markSuccess_updatesToSuccess() {
        when(store.findByGroupAndMessageId("g", "m1")).thenReturn(log(MqConsumeStatus.RECEIVED));
        when(store.updateStatus(1L, MqConsumeStatus.RECEIVED, MqConsumeStatus.SUCCESS, null)).thenReturn(1);

        guard.markSuccess("g", "m1");
        verify(store).updateStatus(1L, MqConsumeStatus.RECEIVED, MqConsumeStatus.SUCCESS, null);
    }

    @Test
    void markFailed_dead() {
        when(store.findByGroupAndMessageId("g", "m1")).thenReturn(log(MqConsumeStatus.RECEIVED));
        when(store.updateStatus(1L, MqConsumeStatus.RECEIVED, MqConsumeStatus.DEAD, "err")).thenReturn(1);

        guard.markFailed("g", "m1", MqConsumeStatus.DEAD, "err");
        verify(store).updateStatus(1L, MqConsumeStatus.RECEIVED, MqConsumeStatus.DEAD, "err");
    }
}
