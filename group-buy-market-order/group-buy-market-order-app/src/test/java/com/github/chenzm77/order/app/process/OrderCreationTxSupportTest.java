package com.github.chenzm77.order.app.process;

import com.github.chenzm77.order.app.integration.outbound.event.OrderCreationAbortedEvent;
import com.github.chenzm77.order.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.order.app.port.OrderCreationProcessRepository;
import com.github.chenzm77.order.app.process.model.OrderCreationProcessState;
import com.github.chenzm77.order.types.common.Constants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderCreationTxSupportTest {

    @Mock private OrderCreationProcessRepository processRepository;
    @Mock private IntegrationMessagePublisher messagePublisher;
    private OrderCreationTxSupport txSupport;

    @BeforeEach
    void setUp() throws Exception {
        txSupport = new OrderCreationTxSupport();
        inject("processRepository", processRepository);
        inject("messagePublisher", messagePublisher);
    }

    @Test
    void abortByRecovery_writesDecisionAndOutboxTogether() throws Exception {
        Transactional annotation = OrderCreationTxSupport.class
                .getMethod("abortByRecovery", OrderCreationProcessState.class, long.class)
                .getAnnotation(Transactional.class);
        assertNotNull(annotation);
        assertEquals(Propagation.REQUIRES_NEW, annotation.propagation());

        OrderCreationProcessState process = OrderCreationProcessState.builder()
                .orderId(10001L).requestId("r1").orderType(Constants.OrderType.GROUP_BUY)
                .userCouponId(500L).requestSnapshotJson("{\"activityId\":300}").build();
        when(processRepository.casToAbortedByRecovery(10001L,
                "ORDER_CREATION_TIMEOUT", "decision deadline exceeded", 200L)).thenReturn(1);

        assertTrue(txSupport.abortByRecovery(process, 200L));

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(messagePublisher).publish(eq(Constants.MqTopic.ORDER_EVENT),
                eq(Constants.MqTag.ORDER_CREATION_ABORTED), payload.capture(),
                eq("10001"), eq("OrderCreationAborted:10001"), isNull());
        OrderCreationAbortedEvent message = (OrderCreationAbortedEvent) payload.getValue();
        assertEquals(Long.valueOf(10001L), message.getOrderId());
        assertEquals(Long.valueOf(300L), message.getActivityId());
    }

    @Test
    void abortByRecovery_casLostDoesNotPublish() {
        OrderCreationProcessState process = OrderCreationProcessState.builder().orderId(10001L).build();
        when(processRepository.casToAbortedByRecovery(anyLong(), anyString(), anyString(), anyLong()))
                .thenReturn(0);

        assertFalse(txSupport.abortByRecovery(process, 200L));
        verifyNoInteractions(messagePublisher);
    }

    private void inject(String fieldName, Object value) throws Exception {
        java.lang.reflect.Field field = OrderCreationTxSupport.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(txSupport, value);
    }
}
