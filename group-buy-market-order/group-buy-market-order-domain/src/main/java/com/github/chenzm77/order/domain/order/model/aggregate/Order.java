package com.github.chenzm77.order.domain.order.model.aggregate;

import com.github.chenzm77.order.domain.pricing.PriceQuote;
import com.github.chenzm77.order.domain.pricing.PriceSnapshot;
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
    /** 兼容镜像：定义为 payableAmount 的别名，历史数据与 payableAmount 相同；新代码以 payableAmount 为权威 */
    private Long amount;
    private Long addressId;
    /** v2.1：使用的用户券（可选） */
    private Long userCouponId;
    /** v2.1：权威计价字段 */
    private Long originalAmount;
    private Long activityDiscountAmount;
    private Long couponDiscountAmount;
    private Long payableAmount;
    private String priceRuleVersion;
    /** v2.1：价格快照 JSON（PriceSnapshot） */
    private String priceSnapshotJson;
    /** 乐观锁版本 */
    private Long version;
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
                .version(0L)
                .status(Constants.OrderStatus.CREATED)
                .createTime(now).updateTime(now).build();
    }

    // ===== Saga 内部创建态 =====

    /** v2.1：以 CREATING 内部态创建（资源绑定完成前不可见/不可支付），绑定成功后 markCreated */
    public static Order createCreating(String requestId, Long userId, String orderType, Long spuId, Long skuId,
                                       Long activityId, Long teamId, Long teamMemberId,
                                       Integer quantity, Long amount, Long addressId) {
        Order o = create(requestId, userId, orderType, spuId, skuId,
                activityId, teamId, teamMemberId, quantity, amount, addressId);
        o.status = Constants.OrderStatus.CREATING;
        return o;
    }

    /** CREATING → CREATED：全部资源绑定成功后 */
    public void markCreated() {
        mustBe(Constants.OrderStatus.CREATING);
        this.status = Constants.OrderStatus.CREATED;
        touch();
    }

    /** CREATING → CREATE_FAILED：创建流程失败 */
    public void markCreateFailed() {
        mustBe(Constants.OrderStatus.CREATING);
        this.status = Constants.OrderStatus.CREATE_FAILED;
        touch();
    }

    // ===== v2.1 权威计价 =====

    /** 应用权威计价快照：写入结构化价格列 + 价格快照 JSON；amount 保持 payableAmount 兼容镜像 */
    public void applyPrice(PriceQuote quote) {
        this.originalAmount = quote.getGoodsOriginalAmount();
        this.activityDiscountAmount = quote.getActivityDiscountAmount();
        this.couponDiscountAmount = quote.getCouponDiscountAmount();
        this.payableAmount = quote.getPayableAmount();
        this.priceRuleVersion = quote.getPriceRuleVersion();
        this.amount = quote.getPayableAmount();
        this.priceSnapshotJson = PriceSnapshot.of(quote).toJson();
        this.version = 0L;
        touch();
    }

    /** 反序列化价格快照 */
    public PriceSnapshot getPriceSnapshot() {
        return PriceSnapshot.fromJson(this.priceSnapshotJson);
    }

    /** 是否零元订单（应付金额为 0） */
    public boolean isZeroPay() {
        return this.payableAmount != null && this.payableAmount == 0L;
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
