package com.github.chenzm77.fulfillment.types.common;

public class Constants {

    public static class FulfillmentStatus {
        public static final String WAIT_SHIP = "WAIT_SHIP";
        public static final String SHIPPED = "SHIPPED";
        public static final String ARRIVED = "ARRIVED";
        public static final String RECEIVED = "RECEIVED";
        public static final String CANCELED = "CANCELED";
        public static final String REFUNDED = "REFUNDED";
    }

    public static class MqTopic {
        public static final String FULFILLMENT_COMMAND = "fulfillment.command.topic";
        public static final String FULFILLMENT_EVENT = "fulfillment.event.topic";
    }
}
