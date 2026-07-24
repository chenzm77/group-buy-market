package com.github.chenzm77.order.domain.event;

import com.github.chenzm77.order.types.event.BaseEvent;
import lombok.Getter;

/**
 * 订单服务向其他核心服务发送的异步命令事件。
 *
 * <p>这些事件先按订单服务视角定义，等 payment / fulfillment / refund 等服务生成后，
 * 由对应服务消费这些 command topic 即可。库存、拼团服务已存在 API，当前也可先通过
 * 消费者或后续服务实现对接。</p>
 */
public class OrderCommandEvents {

    @Getter
    public static class MarkInventoryDeductionSuccessCommand extends BaseEvent {
        private static final long serialVersionUID = 1L;
        private final String requestId;
        private final Long orderId;

        public MarkInventoryDeductionSuccessCommand(String requestId, Long orderId) {
            this.requestId = requestId;
            this.orderId = orderId;
        }
    }

    @Getter
    public static class OrderCloseDelayMessage extends BaseEvent {
        private static final long serialVersionUID = 1L;
        private final Long orderId;
        private final String orderType;
        private final Long userId;

        public OrderCloseDelayMessage(Long orderId, String orderType, Long userId) {
            this.orderId = orderId;
            this.orderType = orderType;
            this.userId = userId;
        }
    }

    @Getter
    public static class BindGroupOrderCommand extends BaseEvent {
        private static final long serialVersionUID = 1L;
        private final Long teamMemberId;
        private final Long orderId;

        public BindGroupOrderCommand(Long teamMemberId, Long orderId) {
            this.teamMemberId = teamMemberId;
            this.orderId = orderId;
        }
    }

    @Getter
    public static class ReleaseInventoryCommand extends BaseEvent {
        private static final long serialVersionUID = 1L;
        private final Long orderId;
        private final Long skuId;
        private final Long activityId;
        private final Integer quantity;

        public ReleaseInventoryCommand(Long orderId, Long skuId, Long activityId, Integer quantity) {
            this.orderId = orderId;
            this.skuId = skuId;
            this.activityId = activityId;
            this.quantity = quantity;
        }
    }

    @Getter
    public static class CancelGroupMemberCommand extends BaseEvent {
        private static final long serialVersionUID = 1L;
        private final Long teamMemberId;

        public CancelGroupMemberCommand(Long teamMemberId) {
            this.teamMemberId = teamMemberId;
        }
    }

    @Getter
    public static class ConfirmInventoryCommand extends BaseEvent {
        private static final long serialVersionUID = 1L;
        private final Long orderId;
        private final Long skuId;
        private final Long activityId;
        private final Integer quantity;

        public ConfirmInventoryCommand(Long orderId, Long skuId, Long activityId, Integer quantity) {
            this.orderId = orderId;
            this.skuId = skuId;
            this.activityId = activityId;
            this.quantity = quantity;
        }
    }

    @Getter
    public static class GroupMemberPaidCommand extends BaseEvent {
        private static final long serialVersionUID = 1L;
        private final Long teamMemberId;

        public GroupMemberPaidCommand(Long teamMemberId) {
            this.teamMemberId = teamMemberId;
        }
    }

    @Getter
    public static class CreateFulfillmentCommand extends BaseEvent {
        private static final long serialVersionUID = 1L;
        private final Long orderId;

        public CreateFulfillmentCommand(Long orderId) {
            this.orderId = orderId;
        }
    }

    @Getter
    public static class RefundPaymentCommand extends BaseEvent {
        private static final long serialVersionUID = 1L;
        private final Long orderId;
        private final String reason;

        public RefundPaymentCommand(Long orderId, String reason) {
            this.orderId = orderId;
            this.reason = reason;
        }
    }

    @Getter
    public static class RefundInventoryCommand extends BaseEvent {
        private static final long serialVersionUID = 1L;
        private final Long refundId;
        private final Long orderId;
        private final Long skuId;
        private final Long activityId;
        private final Integer quantity;

        public RefundInventoryCommand(Long refundId, Long orderId, Long skuId, Long activityId, Integer quantity) {
            this.refundId = refundId;
            this.orderId = orderId;
            this.skuId = skuId;
            this.activityId = activityId;
            this.quantity = quantity;
        }
    }

    @Getter
    public static class RefundGroupMemberCommand extends BaseEvent {
        private static final long serialVersionUID = 1L;
        private final Long teamMemberId;
        private final Long refundId;

        public RefundGroupMemberCommand(Long teamMemberId, Long refundId) {
            this.teamMemberId = teamMemberId;
            this.refundId = refundId;
        }
    }
}
