package com.github.chenzm77.order.types.common;

public class Constants {

    public static class MqTopic {
        // ===== v2.1 目标 Topic =====
        public static final String ORDER_EVENT = "order.event.topic";
        public static final String ORDER_DELAY_COMMAND = "order.delay.command.topic";
        public static final String GROUPBUY_COMMAND = "groupbuy.command.topic";
        public static final String INVENTORY_COMMAND = "inventory.command.topic";
        public static final String REFUND_COMMAND = "refund.command.topic";
        public static final String FULFILLMENT_COMMAND = "fulfillment.command.topic";
        public static final String GROUPBUY_EVENT = "groupbuy.event.topic";
        public static final String PAYMENT_EVENT = "payment.event.topic";
        public static final String REFUND_EVENT = "refund.event.topic";
        public static final String FULFILLMENT_EVENT = "fulfillment.event.topic";
        public static final String MARKETING_COMMAND = "marketing.command.topic";

        // ===== v2.0 旧行为 topic，迁移过渡期保留（双写/旧 consumer 兼容），稳定后删除 =====
        public static final String ORDER_DELAY_CANCEL = "order.delay.cancel";
        public static final String INVENTORY_CONFIRM = "inventory.confirm";
        public static final String INVENTORY_RELEASE = "inventory.release";
        public static final String INVENTORY_REFUND = "inventory.refund";
        public static final String GROUPBUY_MEMBER_PAID = "groupbuy.member.paid";
        public static final String GROUPBUY_MEMBER_CANCEL = "groupbuy.member.cancel";
        public static final String GROUPBUY_MEMBER_REFUND = "groupbuy.member.refund";
        public static final String GROUPBUY_TEAM_TIMEOUT = "groupbuy.team.timeout";
        public static final String FULFILLMENT_CREATE = "fulfillment.command.topic";
    }

    public static class MqTag {
        // groupbuy.command.topic
        public static final String MARK_GROUP_MEMBER_PAID = "MarkGroupMemberPaid";
        public static final String CANCEL_GROUP_MEMBER = "CancelGroupMember";
        public static final String REFUND_GROUP_MEMBER = "RefundGroupMember";
        public static final String CLOSE_EXPIRED_TEAM = "CloseExpiredTeam";

        // inventory.command.topic
        public static final String CONFIRM_INVENTORY = "ConfirmInventory";
        public static final String RELEASE_INVENTORY = "ReleaseInventory";
        public static final String REFUND_INVENTORY = "RefundInventory";

        // fulfillment.command.topic
        public static final String CREATE_FULFILLMENT = "CreateFulfillment";
        public static final String RECEIVE_FULFILLMENT = "ReceiveFulfillment";
        public static final String REFUND_FULFILLMENT = "RefundFulfillment";

        // refund.command.topic
        public static final String CREATE_SYSTEM_REFUND = "CreateSystemRefund";

        // order.event.topic
        public static final String ORDER_READY_TO_SHIP = "OrderReadyToShip";
        public static final String ORDER_REFUNDED = "OrderRefunded";

        // order.delay.command.topic
        public static final String CANCEL_UNPAID_ORDER = "CancelUnpaidOrder";

        // groupbuy.event.topic
        public static final String TEAM_OPENED = "TeamOpened";
        public static final String TEAM_JOINED = "TeamJoined";
        public static final String TEAM_MEMBER_RELEASED = "TeamMemberReleased";
        public static final String TEAM_SUCCEEDED = "TeamSucceeded";
        public static final String TEAM_CLOSED = "TeamClosed";

        // payment.event.topic
        public static final String PAYMENT_SUCCEEDED = "PaymentSucceeded";
        public static final String PAYMENT_REFUNDED = "PaymentRefunded";

        // refund.event.topic
        public static final String REFUND_APPLIED = "RefundApplied";
        public static final String REFUND_APPROVED = "RefundApproved";
        public static final String REFUND_REJECTED = "RefundRejected";
        public static final String REFUND_SUCCEEDED = "RefundSucceeded";

        // fulfillment.event.topic
        public static final String FULFILLMENT_SHIPPED = "FulfillmentShipped";
        public static final String FULFILLMENT_ARRIVED = "FulfillmentArrived";
        public static final String USE_COUPON = "UseCoupon";
        public static final String RELEASE_COUPON = "ReleaseCoupon";
        public static final String RESTORE_COUPON = "RestoreCoupon";
    }

    public static class OrderType {
        public static final String NORMAL = "NORMAL";
        public static final String GROUP_BUY = "GROUP_BUY";
    }

    /** 计价规则版本：normal/activity + coupon 直减，payableAmount = max(0, dealAmount - couponDiscount) */
    public static class PriceRuleVersion {
        public static final String V1 = "PRICE_RULE_V1";
    }

    public static class OrderStatus {
        public static final String CREATING = "CREATING";
        public static final String CREATE_FAILED = "CREATE_FAILED";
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

    /** 下单创建 Saga 阶段 */
    public static class SagaPhase {
        public static final String STARTED = "STARTED";
        public static final String COUPON_RESERVED = "COUPON_RESERVED";
        public static final String INVENTORY_RESERVED = "INVENTORY_RESERVED";
        public static final String GROUP_RESERVED = "GROUP_RESERVED";
        public static final String ORDER_CREATED = "ORDER_CREATED";
        public static final String RESOURCES_BINDING = "RESOURCES_BINDING";
        public static final String COMPLETED = "COMPLETED";
        public static final String COMPENSATING = "COMPENSATING";
        public static final String COMPENSATED = "COMPENSATED";
        public static final String FAILED = "FAILED";
    }

    /** 下单创建 Saga 整体状态 */
    public static class SagaStatus {
        public static final String STARTED = "STARTED";
        public static final String COMPLETED = "COMPLETED";
        public static final String COMPENSATING = "COMPENSATING";
        public static final String COMPENSATED = "COMPENSATED";
        public static final String FAILED = "FAILED";
    }
}
