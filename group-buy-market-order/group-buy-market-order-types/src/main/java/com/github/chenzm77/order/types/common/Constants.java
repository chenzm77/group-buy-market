package com.github.chenzm77.order.types.common;

public class Constants {

    public static class MqTopic {
        public static final String ORDER_DELAY_CANCEL = "order.delay.cancel";
        public static final String INVENTORY_COMMAND = "inventory.command.topic";
        public static final String GROUPBUY_COMMAND = "groupbuy.command.topic";
        public static final String FULFILLMENT_COMMAND = "fulfillment.command.topic";
    }

    public static class OrderType {
        public static final String NORMAL = "NORMAL";
        public static final String GROUP_BUY = "GROUP_BUY";
    }

    public static class OrderStatus {
        public static final String CREATED = "CREATED";
        public static final String WAIT_GROUP = "WAIT_GROUP";
        public static final String WAIT_SHIP = "WAIT_SHIP";
        public static final String SHIPPED = "SHIPPED";
        public static final String RECEIVED = "RECEIVED";
        public static final String CANCELLED = "CANCELLED";
        public static final String REFUND_APPLYING = "REFUND_APPLYING";
        public static final String REFUNDING = "REFUNDING";
        public static final String REFUNDED = "REFUNDED";
        public static final String CLOSED = "CLOSED";
    }

    public static class GroupAction {
        public static final String OPEN_TEAM = "OPEN_TEAM";
        public static final String JOIN_TEAM = "JOIN_TEAM";
    }
}
