package com.github.chenzm77.fulfillment.types.common;

public class Constants {

    public static class FulfillmentStatus {
        public static final String WAIT_SHIP = "WAIT_SHIP";
        public static final String SHIPPED = "SHIPPED";
        public static final String ARRIVED = "ARRIVED";
        public static final String RECEIVED = "RECEIVED";
        public static final String CANCELED = "CANCELED";
    }

    public static class MqTopic {
        public static final String FULFILLMENT_COMMAND = "fulfillment.command.topic";
        public static final String FULFILLMENT_EVENT = "fulfillment.event.topic";
    }

    public static class MqTag {
        public static final String CREATE_FULFILLMENT = "CreateFulfillment";
        public static final String CANCEL_FULFILLMENT = "CancelFulfillment";
        public static final String FULFILLMENT_CANCELED = "FulfillmentCanceled";
        public static final String FULFILLMENT_CANCEL_REJECTED = "FulfillmentCancelRejected";
        public static final String FULFILLMENT_RECEIVED = "FulfillmentReceived";
        public static final String FULFILLMENT_SHIPPED = "FulfillmentShipped";
        public static final String FULFILLMENT_ARRIVED = "FulfillmentArrived";
    }
}
