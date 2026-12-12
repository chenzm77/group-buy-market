package com.github.chenzm77.order.domain.order.model.aggregate;

import com.github.chenzm77.order.domain.order.model.entity.OrderItem;
import com.github.chenzm77.order.domain.order.model.valueobject.PriceQuote;
import com.github.chenzm77.order.domain.order.model.valueobject.PriceSnapshot;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.order.domain.order.model.valueobject.ShippingAddress;
import lombok.AllArgsConstructor; import lombok.Builder; import lombok.Data; import lombok.NoArgsConstructor;

import java.io.Serializable; import java.time.Instant;
import java.util.List;
import java.util.Objects;

import static com.github.chenzm77.order.types.common.Constants.SystemRefundStatus.*;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Order implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    /** 对外展示与查询的不可枚举订单号；内部关联仍使用 id */
    private String orderNo;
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
    private ShippingAddress shippingAddress;
    private String afterSalesStatus;
    private long refundVersion;
    @Builder.Default
    private String systemRefundStatus = NONE;
    private String systemRefundNo;
    private long systemRefundVersion;
    private String systemRefundReason;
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
    /** 多 SKU 明细（一单一 SPU、多 SKU、同 SKU 合并） */
    private List<OrderItem> items;
    /** 乐观锁版本 */
    private Long version;
    private Long paymentDeadlineAt; // Unix 毫秒
    private String status;
    private Long createTime;
    private Long updateTime;

    public boolean startSystemRefund(String reason) {
        if (systemRefundNo != null) return false;
        systemRefundNo = "SYS_" + id;
        systemRefundReason = reason;
        systemRefundStatus = REFUNDING;
        systemRefundVersion = 1;
        return true;
    }

    public boolean retrySystemRefund(long expectedVersion) {
        if (!FAILED.equals(systemRefundStatus) || systemRefundVersion != expectedVersion) return false;
        systemRefundStatus = REFUNDING;
        systemRefundVersion++;
        return true;
    }

    public boolean recordSystemRefundSuccess() {
        if (!REFUNDING.equals(systemRefundStatus) && !FAILED.equals(systemRefundStatus)) return false;
        systemRefundStatus = REFUNDED;
        return true;
    }

    public boolean recordSystemRefundFailure(long executionVersion) {
        if (!REFUNDING.equals(systemRefundStatus) || systemRefundVersion != executionVersion) return false;
        systemRefundStatus = FAILED;
        return true;
    }

    public void assertSystemRefundMatches(String refundNo, Long refundAmount) {
        Long expectedAmount = payableAmount == null ? amount : payableAmount;
        if (systemRefundNo == null || !systemRefundNo.equals(refundNo)
                || !Objects.equals(expectedAmount, refundAmount)) {
            throw new IllegalArgumentException("系统退款结果与订单流水或金额不一致 orderId=" + id);
        }
    }

    // ===== 工厂方法 =====
    public static Order create(String requestId, Long userId, String orderType, Long spuId, Long skuId,
                                Long activityId, Long teamId, Long teamMemberId,
                                Integer quantity, Long amount, Long addressId) {
        long now = Instant.now().getEpochSecond();
        return Order.builder()
                .orderNo(java.util.UUID.randomUUID().toString().replace("-", ""))
                .requestId(requestId).userId(userId).orderType(orderType)
                .spuId(spuId).skuId(skuId).activityId(activityId)
                .teamId(teamId).teamMemberId(teamMemberId)
                .quantity(quantity).amount(amount).addressId(addressId)
                .version(0L)
                .status(Constants.OrderStatus.CREATED)
                .createTime(now).updateTime(now).build();
    }

    /**
     * TCC：直接创建 CREATED 订单（orderId 由 Process 预先分配，Try 前稳定）。
     * 一单一 SPU、多 SKU；amount 继续镜像 payable_amount。
     */
    public static Order createDirect(Long orderId, String requestId, Long userId, String orderType, Long spuId,
                                     Long activityId, Long teamId, Long teamMemberId, Long addressId,
                                     Long userCouponId, PriceQuote quote, List<OrderItem> items) {
        long now = Instant.now().getEpochSecond();
        Order o = Order.builder()
                .id(orderId).orderNo(java.util.UUID.randomUUID().toString().replace("-", ""))
                .requestId(requestId).userId(userId).orderType(orderType)
                .spuId(spuId).activityId(activityId).teamId(teamId).teamMemberId(teamMemberId)
                .addressId(addressId).userCouponId(userCouponId)
                .originalAmount(quote.getGoodsOriginalAmount())
                .activityDiscountAmount(quote.getActivityDiscountAmount())
                .couponDiscountAmount(quote.getCouponDiscountAmount())
                .payableAmount(quote.getPayableAmount())
                .amount(quote.getPayableAmount())
                .priceRuleVersion(quote.getPriceRuleVersion())
                .priceSnapshotJson(PriceSnapshot.of(quote).toJson())
                .items(items).version(0L).status(Constants.OrderStatus.CREATED)
                .createTime(now).updateTime(now).build();
        return o;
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

    // ===== 业务动作方法 =====

    /** 支付成功：CREATED → WAIT_GROUP（拼团）或 WAIT_SHIP（普通） */
    public void paySuccess() {
        if (!Constants.OrderStatus.CREATED.equals(this.status))
            throw new AppException(
                    ResponseCode.ORDER_STATUS_INVALID.getCode(),
                    "当前状态不可支付",
                    ResponseCode.ORDER_STATUS_INVALID.getCategory());
        if (Constants.OrderType.GROUP_BUY.equals(this.orderType))
            this.status = Constants.OrderStatus.WAIT_GROUP;
        else
            this.status = Constants.OrderStatus.WAIT_SHIP;
        touch();
    }

    /** 成团成功：WAIT_GROUP → WAIT_SHIP */
    public void groupSuccess() {
        if (!Constants.OrderStatus.WAIT_GROUP.equals(this.status))
            throw new AppException(
                    ResponseCode.ORDER_STATUS_INVALID.getCode(),
                    "当前状态不可成团",
                    ResponseCode.ORDER_STATUS_INVALID.getCategory());
        this.status = Constants.OrderStatus.WAIT_SHIP;
        touch();
    }

    /** 用户取消：CREATED → CANCELLED */
    public void cancelByUser() {
        if (!Constants.OrderStatus.CREATED.equals(this.status))
            throw new AppException(
                    ResponseCode.ORDER_STATUS_INVALID.getCode(),
                    "当前状态不可取消",
                    ResponseCode.ORDER_STATUS_INVALID.getCategory());
        this.status = Constants.OrderStatus.CANCELLED;
        touch();
    }

    /**
     * 团超时处理，根据当前状态自动分流：
     * CREATED → CANCELLED（未支付直接取消）
     * WAIT_GROUP → CLOSED（已支付，随后发起退款）
     * 其他状态返回原状态不变
     */
    public String timeoutByGroupFailed() {
        if (isCreated()) {
            this.status = Constants.OrderStatus.CANCELLED;
            touch();
            return Constants.OrderStatus.CANCELLED;
        }
        if (isWaitGroup()) {
            this.status = Constants.OrderStatus.CLOSED;
            touch();
            return Constants.OrderStatus.CLOSED;
        }
        return this.status;
    }

    /** 校验订单所属用户 */
    public void assertOwner(Long userId) {
        if (userId == null || !userId.equals(this.userId))
            throw new AppException(
                    ResponseCode.ORDER_ACCESS_DENIED.getCode(),
                    "无权操作该订单",
                    ResponseCode.ORDER_ACCESS_DENIED.getCategory());
    }

    // ===== 兼容旧方法名 =====
    @Deprecated public void markPaid() { paySuccess(); }
    @Deprecated public void markGroupSuccess() { groupSuccess(); }
    @Deprecated public void cancel() { cancelByUser(); }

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
    public void markClosed() {
        this.status = Constants.OrderStatus.CLOSED; touch();
    }

    private void mustBe(String expected) {
        if (!expected.equals(this.status))
            throw new AppException(
                    ResponseCode.ORDER_STATUS_INVALID.getCode(),
                    "状态不允许",
                    ResponseCode.ORDER_STATUS_INVALID.getCategory());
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
