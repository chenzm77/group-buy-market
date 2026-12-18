package com.github.chenzm77.payment.trigger.job;

import com.github.chenzm77.payment.trigger.Application;
import com.github.chenzm77.payment.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.payment.infrastructure.adapter.outbox.OutboxDispatcher;
import com.github.chenzm77.payment.infrastructure.adapter.outbox.OutboxIntegrationMessagePublisher;
import com.github.chenzm77.payment.infrastructure.adapter.outbox.OutboxWriter;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OutboxJobWiringTest {
    @Test
    void schedulingIsEnabledAndJobDispatchesOneBatch() throws Exception {
        assertTrue(Application.class.isAnnotationPresent(EnableScheduling.class));
        Scheduled scheduled = OutboxDispatchJob.class.getMethod("dispatchPending").getAnnotation(Scheduled.class);
        assertEquals(5000L, scheduled.fixedDelay());
        OutboxDispatcher dispatcher = mock(OutboxDispatcher.class);
        OutboxDispatchJob job = new OutboxDispatchJob();
        ReflectionTestUtils.setField(job, "dispatcher", dispatcher);
        job.dispatchPending();
        verify(dispatcher).dispatchDue(100);
    }

    @Test
    void applicationPortResolvesToOutboxImplementation() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            OutboxWriter writer = mock(OutboxWriter.class);
            context.getBeanFactory().registerSingleton("outboxWriter", writer);
            context.register(OutboxIntegrationMessagePublisher.class);
            context.refresh();
            IntegrationMessagePublisher publisher = context.getBean(IntegrationMessagePublisher.class);
            publisher.publish("payment-event-topic", "TestEvent", "payload", "101", "TestEvent:101", "101");
            verify(writer).publish("payment-event-topic", "TestEvent", "payload", "101", "TestEvent:101", "101");
        }
    }
}
