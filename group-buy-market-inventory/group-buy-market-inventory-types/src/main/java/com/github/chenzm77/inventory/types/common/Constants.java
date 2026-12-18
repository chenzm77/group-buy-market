package com.github.chenzm77.inventory.types.common;

public class Constants {

    public static class RedisKey {
        public static final String STOCK_PREFIX = "inventory:stock:";
        public static final String QUOTA_PREFIX = "inventory:quota:";
    }

    public static class MqTopic {
        /** v2.1 目标命令 Topic（order → inventory 命令） */
        public static final String INVENTORY_COMMAND = "inventory-command-topic";
        /** 创建决策事件 Topic（order → 参与者） */
        public static final String ORDER_EVENT = "order-event-topic";
    }

    public static class MqTag {
        public static final String MARK_ORDER_INVENTORY_SOLD = "MarkOrderInventorySold";
        public static final String RELEASE_ORDER_INVENTORY = "ReleaseOrderInventory";
        public static final String REVERSE_ORDER_INVENTORY = "ReverseOrderInventory";
        public static final String ORDER_CREATION_COMMITTED = "OrderCreationCommitted";
        public static final String ORDER_CREATION_ABORTED = "OrderCreationAborted";
    }

    public static class BizType {
        public static final String CONFIRM = "CONFIRM";
        public static final String RELEASE = "RELEASE";
        public static final String REFUND = "REFUND";
        public static final String COMPENSATE = "COMPENSATE";
    }

    /** 订单库存状态（OrderInventory 聚合状态，TCC 创建链路）。 */
    public static class OrderInventoryStatus {
        public static final String RESERVED = "RESERVED";
        public static final String ORDER_CONFIRMED = "ORDER_CONFIRMED";
        public static final String SOLD = "SOLD";
        public static final String RELEASED = "RELEASED";
        public static final String REFUNDED = "REFUNDED";
        public static final String CREATION_CANCELLED = "CREATION_CANCELLED";
    }
}
