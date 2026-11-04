package com.github.chenzm77.fulfillment.infrastructure.adapter.outbox;

import com.github.chenzm77.fulfillment.app.integration.outbound.event.FulfillmentArrivedEvent;
import com.github.chenzm77.fulfillment.app.integration.outbound.event.FulfillmentShippedEvent;
import com.github.chenzm77.fulfillment.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.fulfillment.app.service.FulfillmentApplicationService;
import com.github.chenzm77.fulfillment.domain.fulfillment.model.aggregate.FulfillmentOrder;
import com.github.chenzm77.fulfillment.domain.service.FulfillmentDomainService;
import com.github.chenzm77.fulfillment.types.common.Constants;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ApplicationMessagePublishingTest {
    @Test
    void shippingAndArrivalKeepContractsAndUseOrderIdForDedup() {
        FulfillmentDomainService domain = mock(FulfillmentDomainService.class);
        IntegrationMessagePublisher messages = mock(IntegrationMessagePublisher.class);
        FulfillmentApplicationService app = new FulfillmentApplicationService();
        ReflectionTestUtils.setField(app, "fulfillmentDomainService", domain);
        ReflectionTestUtils.setField(app, "integrationMessagePublisher", messages);
        FulfillmentOrder order = FulfillmentOrder.builder().orderId(101L)
                .logisticsCompany("company").logisticsNo("L1").build();
        when(domain.ship(101L, "company", "L1")).thenReturn(order);
        when(domain.arrive(101L)).thenReturn(order);

        app.shipFulfillment(101L, "company", "L1");
        app.arriveFulfillment(101L);

        verify(messages).publish(eq(Constants.MqTopic.FULFILLMENT_EVENT), eq(Constants.MqTag.FULFILLMENT_SHIPPED),
                isA(FulfillmentShippedEvent.class), eq("101"), eq("FulfillmentShipped:101"), eq("101"));
        verify(messages).publish(eq(Constants.MqTopic.FULFILLMENT_EVENT), eq(Constants.MqTag.FULFILLMENT_ARRIVED),
                isA(FulfillmentArrivedEvent.class), eq("101"), eq("FulfillmentArrived:101"), eq("101"));
        verifyNoMoreInteractions(messages);
    }
}
