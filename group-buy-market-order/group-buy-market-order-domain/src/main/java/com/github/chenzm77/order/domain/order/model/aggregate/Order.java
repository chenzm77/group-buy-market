package com.github.chenzm77.order.domain.order.model.aggregate;

import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.order.types.exception.AppException;
import lombok.AllArgsConstructor; import lombok.Builder; import lombok.Data; import lombok.NoArgsConstructor;

import java.io.Serializable; import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Order implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    private String requestId;
    private Long userId;
    private String orderType;
    private Long spuId;
    private Long skuId;
    private Long activityId;
    private Long teamId;
    private Long teamMemberId;
    private Integer quantity;
    private Long amount;
    private Long addressId;
    private String status;
    private Long createTime;
    private Long updateTime;

    // ===== 工厂方法 =====
    public static Order create(String requestId, Long userId, String orderType, Long spuId, Long skuId,
                                Long activityId, Long teamId, Long teamMemberId,
                                Integer quantity, Long amount, Long addressId) {
        long now = Instant.now().getEpochSecond();
        return Order.builder()
                .requestId(requestId).userId(userId).orderType(orderType)
                .spuId(spuId).skuId(skuId).activityId(activityId)
                .teamId(teamId).teamMemberId(teamMemberId)
                .quantity(quantity).amount(amount).addressId(addressId)
                .status(Constants.OrderStatus.CREATED)
                .createTime(now).updateTime(now).build();
    }

    // ===== 业务动作方法 =====

    /** 支付成功：CREATED → WAIT_GROUP（拼团）或 WAIT_SHIP（普通） */
    public void paySuccess() {
        if (!Constants.OrderStatus.CREATED.equals(this.status))
            throw new AppException(ResponseCode.ORDER_STATUS_INVALID.getCode(), "当前状态不可支付");
        if (Constants.OrderType.GROUP_BUY.equals(this.orderType))
            this.status = Constants.OrderStatus.WAIT_GROUP;
        else
            this.status = Constants.OrderStatus.WAIT_SHIP;
        touch();
    }

    /** 成团成功：WAIT_GROUP → WAIT_SHIP */
    public void groupSuccess() {
        if (!Constants.OrderStatus.WAIT_GROUP.equals(this.status))
            throw new AppException(ResponseCode.ORDER_STATUS_INVALID.getCode(), "当前状态不可成团");
        this.status = Constants.OrderStatus.WAIT_SHIP;
        touch();
    }

    /** 用户取消：CREATED → CANCELLED */
    public void cancelByUser() {
        if (!Constants.OrderStatus.CREATED.equals(this.status))
            throw new AppException(ResponseCode.ORDER_STATUS_INVALID.getCode(), "当前状态不可取消");
        this.status = Constants.OrderStatus.CANCELLED;
        touch();
    }

    /**
     * 团超时处理，根据当前状态自动分流：
     * CREATED → CANCELLED（未支付直接取消）
     * WAIT_GROUP → REFUNDING（已支付需退款）
     * 其他状态返回原状态不变
     */
    public String timeoutByGroupFailed() {
        if (isCreated()) {
            this.status = Constants.OrderStatus.CANCELLED;
            touch();
            return Constants.OrderStatus.CANCELLED;
        }
        if (isWaitGroup()) {
            this.status = Constants.OrderStatus.REFUNDING;
            touch();
            return Constants.OrderStatus.REFUNDING;
        }
        return this.status;
    }

    /** 校验订单所属用户 */
    public void assertOwner(Long userId) {
        if (!this.userId.equals(userId))
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "无权操作该订单");
    }

    // ===== 兼容旧方法名 =====
    @Deprecated public void markPaid() { paySuccess(); }
    @Deprecated public void markGroupSuccess() { groupSuccess(); }
    @Deprecated public void cancel() { cancelByUser(); }
    @Deprecated public void timeoutRefund() {
        if (!Constants.OrderStatus.WAIT_GROUP.equals(this.status))
            throw new AppException(ResponseCode.ORDER_STATUS_INVALID.getCode(), "当前状态不可超时退款");
        this.status = Constants.OrderStatus.REFUNDING;
        touch();
    }

    /** 履约已发货：WAIT_SHIP → SHIPPED */
    public void markShipped() {
        mustBe(Constants.OrderStatus.WAIT_SHIP); this.status = Constants.OrderStatus.SHIPPED; touch();
    }
    /** 履约已到货：SHIPPED → ARRIVED */
    public void markArrived() {
        mustBe(Constants.OrderStatus.SHIPPED); this.status = Constants.OrderStatus.ARRIVED; touch();
    }
    /** 用户确认收货：ARRIVED → RECEIVED */
    public void markReceived() {
        mustBe(Constants.OrderStatus.ARRIVED); this.status = Constants.OrderStatus.RECEIVED; touch();
    }
    public void markRefundApplying() {
        mustBe(Constants.OrderStatus.RECEIVED);
        this.status = Constants.OrderStatus.REFUND_APPLYING; touch();
    }
    public void markRefunding() {
        mustBe(Constants.OrderStatus.REFUND_APPLYING);
        this.status = Constants.OrderStatus.REFUNDING; touch();
    }
    public void markRefundRejected() {
        mustBe(Constants.OrderStatus.REFUND_APPLYING);
        this.status = Constants.OrderStatus.REFUND_REJECTED; touch();
    }
    public void markRefunded() {
        mustBe(Constants.OrderStatus.REFUNDING);
        this.status = Constants.OrderStatus.REFUNDED; touch();
    }
    public void markClosed() {
        this.status = Constants.OrderStatus.CLOSED; touch();
    }

    private void mustBe(String expected) {
        if (!expected.equals(this.status))
            throw new AppException(ResponseCode.ORDER_STATUS_INVALID.getCode(), "状态不允许");
    }
    private void touch() {
        this.updateTime = Instant.now().getEpochSecond();
    }

    public boolean isGroupBuy() {
        return Constants.OrderType.GROUP_BUY.equals(this.orderType);
    }
    public boolean isCreated() {
        return Constants.OrderStatus.CREATED.equals(this.status);
    }
    public boolean isWaitGroup() {
        return Constants.OrderStatus.WAIT_GROUP.equals(this.status);
    }
}
