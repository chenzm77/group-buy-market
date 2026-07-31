package com.github.chenzm77.inventory.types.common;

public class Constants {

    public static class RedisKey {
        public static final String STOCK_PREFIX = "inventory:stock:";
        public static final String QUOTA_PREFIX = "inventory:quota:";
    }

    public static class MqTopic {
        public static final String CONFIRM_INVENTORY = "inventory.confirm";
        public static final String RELEASE_INVENTORY = "inventory.release";
        public static final String REFUND_INVENTORY = "inventory.refund";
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
