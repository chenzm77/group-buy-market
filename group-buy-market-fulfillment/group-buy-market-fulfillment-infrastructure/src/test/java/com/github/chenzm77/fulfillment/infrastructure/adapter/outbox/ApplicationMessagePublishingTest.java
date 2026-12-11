package com.github.chenzm77.fulfillment.infrastructure.adapter.outbox;

import com.github.chenzm77.fulfillment.api.dto.ArriveFulfillmentCommandDTO;
import com.github.chenzm77.fulfillment.api.dto.ShipFulfillmentCommandDTO;
import com.github.chenzm77.fulfillment.app.integration.outbound.event.FulfillmentArrivedEvent;
import com.github.chenzm77.fulfillment.app.integration.outbound.event.FulfillmentShippedEvent;
import com.github.chenzm77.fulfillment.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.fulfillment.app.service.FulfillmentApplicationService;
import com.github.chenzm77.fulfillment.domain.fulfillment.model.aggregate.FulfillmentOrder;
import com.github.chenzm77.fulfillment.domain.fulfillment.repository.FulfillmentOrderRepository;
import com.github.chenzm77.fulfillment.types.common.Constants;
import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ApplicationMessagePublishingTest {
    @Test
    void shippingAndArrivalKeepContractsAndUseOrderIdForDedup() {
        FulfillmentOrderRepository orders = mock(FulfillmentOrderRepository.class);
        IntegrationMessagePublisher messages = mock(IntegrationMessagePublisher.class);
        FulfillmentApplicationService app = new FulfillmentApplicationService(orders, messages);
        FulfillmentOrder order = FulfillmentOrder.builder().orderId(101L)
                .status("WAIT_SHIP").build();
        when(orders.lockByOrderId(101L)).thenReturn(order);

        app.shipFulfillment(ShipFulfillmentCommandDTO.builder().orderId(101L)
                .logisticsCompany("company").logisticsNo("L1").build());
        app.arriveFulfillment(ArriveFulfillmentCommandDTO.builder().orderId(101L).build());

        verify(messages).publish(eq(Constants.MqTopic.FULFILLMENT_EVENT), eq(Constants.MqTag.FULFILLMENT_SHIPPED),
                isA(FulfillmentShippedEvent.class), eq("101"), eq("FulfillmentShipped:101"), eq("101"));
        verify(messages).publish(eq(Constants.MqTopic.FULFILLMENT_EVENT), eq(Constants.MqTag.FULFILLMENT_ARRIVED),
                isA(FulfillmentArrivedEvent.class), eq("101"), eq("FulfillmentArrived:101"), eq("101"));
        verifyNoMoreInteractions(messages);
    }
}
