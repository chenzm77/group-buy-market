package com.github.chenzm77.marketing.types.common;

public class Constants {

    public static class CouponStatus {
        public static final String AVAILABLE = "AVAILABLE";
        public static final String RESERVING = "RESERVING";
        public static final String LOCKED = "LOCKED";
        public static final String USED = "USED";
        public static final String EXPIRED = "EXPIRED";
    }

    public static class CouponTemplateStatus {
        public static final String DRAFT = "DRAFT";
        public static final String ACTIVE = "ACTIVE";
        public static final String STOPPED = "STOPPED";
        public static final String EXPIRED = "EXPIRED";
    }

    public static class EffectiveType {
        public static final String FIXED_RANGE = "FIXED_RANGE";
        public static final String AFTER_RECEIVE = "AFTER_RECEIVE";
    }

    public static class LotteryPrizeType {
        public static final String COUPON = "COUPON";
        public static final String NONE = "NONE";
    }

    public static class DrawResult {
        public static final String HIT = "HIT";
        public static final String NONE = "NONE";
    }

    public static class LotteryActivityStatus {
        public static final String ACTIVE = "ACTIVE";
        public static final String STOPPED = "STOPPED";
        public static final String EXPIRED = "EXPIRED";
    }

    public static class MqTopic {
        public static final String MARKETING_COMMAND = "marketing.command.topic";
    }

    public static class MqTag {
        public static final String USE_COUPON = "UseCoupon";
        public static final String RELEASE_COUPON = "ReleaseCoupon";
        public static final String RESTORE_COUPON = "RestoreCoupon";
    }
}
