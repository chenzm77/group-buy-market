package com.github.chenzm77.inventory.types.common;

public class Constants {

    public static class RedisKey {
        public static final String STOCK_PREFIX = "inventory:stock:";
        public static final String QUOTA_PREFIX = "inventory:quota:";
    }

    public static class MqTopic {
        /** v2.1 目标命令 Topic（order → inventory 命令） */
        public static final String INVENTORY_COMMAND = "inventory.command.topic";
    }

    public static class MqTag {
        public static final String CONFIRM_INVENTORY = "ConfirmInventory";
        public static final String RELEASE_INVENTORY = "ReleaseInventory";
        public static final String REFUND_INVENTORY = "RefundInventory";
    }

    public static class BizType {
        public static final String CONFIRM = "CONFIRM";
        public static final String RELEASE = "RELEASE";
        public static final String REFUND = "REFUND";
        public static final String COMPENSATE = "COMPENSATE";
    }

    public static class DeductionStatus {
        public static final String PROCESSING = "PROCESSING";
        public static final String SUCCESS = "SUCCESS";
        public static final String FAILED = "FAILED";
        public static final String COMPENSATED = "COMPENSATED";
    }

    /** v2.0：订单库存状态（OrderInventory 聚合状态） */
    public static class OrderInventoryStatus {
        public static final String LOCK_PROCESSING = "LOCK_PROCESSING";
        public static final String LOCKED = "LOCKED";
        public static final String CONFIRMED = "CONFIRMED";
        public static final String RELEASED = "RELEASED";
        public static final String REFUNDED = "REFUNDED";
        public static final String COMPENSATED = "COMPENSATED";
        public static final String FAILED = "FAILED";
    }
}
