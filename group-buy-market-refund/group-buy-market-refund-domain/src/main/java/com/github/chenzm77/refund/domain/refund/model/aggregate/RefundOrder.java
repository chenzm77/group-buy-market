package com.github.chenzm77.refund.domain.refund.model.aggregate;

import com.github.chenzm77.refund.types.common.Constants;
import com.github.chenzm77.refund.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.*;

import java.io.Serializable;
import java.time.Instant;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class RefundOrder implements Serializable {
    private Long id;
    private String refundNo;
    private Long orderId;
    private Long userId;
    private String reason;
    private String status;
    private Long approveUserId;
    private Long approveTime;
    private String rejectReason;
    private String failReason;
    private String returnLogisticsCompany;
    private String returnLogisticsNo;
    private Long returnShipTime;
    private Long refundTime;
    private Long createTime;
    private Long updateTime;

    public static RefundOrder apply(String refundNo, Long orderId, Long userId, String reason) {
        long now = Instant.now().getEpochSecond();
        return RefundOrder.builder().refundNo(refundNo).orderId(orderId).userId(userId)
                .reason(reason).status(Constants.RefundStatus.APPLIED).createTime(now).updateTime(now).build();
    }

    /** 审批通过：APPLIED → APPROVED */
    public void approve(Long approveUserId) {
        mustBe(Constants.RefundStatus.APPLIED);
        this.status = Constants.RefundStatus.APPROVED;
        this.approveUserId = approveUserId;
        this.approveTime = Instant.now().getEpochSecond();
        touch();
    }

    /** 审批拒绝：APPLIED → REJECTED */
    public void reject(String rejectReason) {
        mustBe(Constants.RefundStatus.APPLIED);
        this.status = Constants.RefundStatus.REJECTED;
        this.rejectReason = rejectReason;
        touch();
    }

    /** 用户退货发货：APPROVED → RETURN_SHIPPED */
    public void shipGoods(String logisticsCompany, String logisticsNo) {
        mustBe(Constants.RefundStatus.APPROVED);
        this.returnLogisticsCompany = logisticsCompany;
        this.returnLogisticsNo = logisticsNo;
        this.returnShipTime = Instant.now().getEpochSecond();
        this.status = Constants.RefundStatus.RETURN_SHIPPED;
        touch();
    }

    /** 管理员确认退款：RETURN_SHIPPED → REFUNDING */
    public void refunding() {
        if (Constants.RefundStatus.SUCCESS.equals(this.status)) return;
        mustBe(Constants.RefundStatus.RETURN_SHIPPED);
        this.status = Constants.RefundStatus.REFUNDING;
        touch();
    }

    /** 支付退款成功：REFUNDING → SUCCESS */
    public void success() {
        this.status = Constants.RefundStatus.SUCCESS;
        this.refundTime = Instant.now().getEpochSecond();
        touch();
    }

    /** 退款失败：REFUNDING → FAILED */
    public void fail(String failReason) {
        mustBe(Constants.RefundStatus.REFUNDING);
        this.status = Constants.RefundStatus.FAILED;
        this.failReason = failReason;
        touch();
    }

    /** 订单资源的用户归属检查，不允许仅凭 refundId 操作他人的退单。 */
    public void assertOwner(Long currentUserId) {
        if (currentUserId == null || !currentUserId.equals(userId)) {
            throw new AppException(ResponseCode.REFUND_ACCESS_DENIED.getCode(),
                    ResponseCode.REFUND_ACCESS_DENIED.getInfo(), ResponseCode.REFUND_ACCESS_DENIED.getCategory());
        }
    }

    public boolean isApplied() { return Constants.RefundStatus.APPLIED.equals(this.status); }
    public boolean isSuccess() { return Constants.RefundStatus.SUCCESS.equals(this.status); }

    private void mustBe(String expected) {
        if (!expected.equals(this.status))
            throw new AppException(
                    ResponseCode.REFUND_STATUS_INVALID.getCode(),
                    "退单状态不允许",
                    ResponseCode.REFUND_STATUS_INVALID.getCategory());
    }
    private void touch() { this.updateTime = Instant.now().getEpochSecond(); }
}
