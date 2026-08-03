package com.github.chenzm77.order.types.common;

public class Constants {

    public static class MqTopic {
        public static final String ORDER_DELAY_CANCEL = "order.delay.cancel";

        // v2.0：行为 topic，与下游消费者监听 topic 对齐
        public static final String INVENTORY_CONFIRM = "inventory.confirm";
        public static final String INVENTORY_RELEASE = "inventory.release";
        public static final String INVENTORY_REFUND = "inventory.refund";

        public static final String GROUPBUY_MEMBER_PAID = "groupbuy.member.paid";
        public static final String GROUPBUY_MEMBER_CANCEL = "groupbuy.member.cancel";
        public static final String GROUPBUY_MEMBER_REFUND = "groupbuy.member.refund";
        public static final String GROUPBUY_TEAM_TIMEOUT = "groupbuy.team.timeout";

        public static final String FULFILLMENT_CREATE = "fulfillment.command.topic";

        // 保留旧 topic 常量便于过渡
        @Deprecated public static final String INVENTORY_COMMAND = "inventory.command.topic";
        @Deprecated public static final String GROUPBUY_COMMAND = "groupbuy.command.topic";
        @Deprecated public static final String FULFILLMENT_COMMAND = "fulfillment.command.topic";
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
        public static final String ARRIVED = "ARRIVED";
        public static final String RECEIVED = "RECEIVED";
        public static final String CANCELLED = "CANCELLED";
        public static final String REFUND_APPLYING = "REFUND_APPLYING";
        public static final String REFUND_REJECTED = "REFUND_REJECTED";
        public static final String REFUNDING = "REFUNDING";
        public static final String REFUNDED = "REFUNDED";
        public static final String CLOSED = "CLOSED";
    }

    public static class GroupAction {
        public static final String OPEN_TEAM = "OPEN_TEAM";
        public static final String JOIN_TEAM = "JOIN_TEAM";
    }
}
