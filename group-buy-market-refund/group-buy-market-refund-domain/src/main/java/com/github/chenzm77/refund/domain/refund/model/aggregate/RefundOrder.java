package com.github.chenzm77.refund.domain.refund.model.aggregate;

import com.github.chenzm77.refund.types.enums.ResponseCode;
import com.github.chenzm77.refund.types.exception.AppException;
import lombok.*;

import java.io.Serializable;
import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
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
    private Long createTime;
    private Long updateTime;

    public static RefundOrder apply(String refundNo, Long orderId, Long userId, String reason) {
        long now = Instant.now().getEpochSecond();
        return RefundOrder.builder().refundNo(refundNo).orderId(orderId).userId(userId).reason(reason).status("APPLIED").createTime(now).updateTime(now).build();
    }

    public void approve(Long approveUserId) {
        mustBe("APPLIED");
        this.status = "APPROVED";
        this.approveUserId = approveUserId;
        this.approveTime = Instant.now().getEpochSecond();
        touch();
    }

    public void reject(String rejectReason) {
        mustBe("APPLIED");
        this.status = "REJECTED";
        this.rejectReason = rejectReason;
        touch();
    }

    public void refunding() {
        if ("SUCCESS".equals(this.status)) return;
        mustBe("APPROVED");
        this.status = "REFUNDING";
        touch();
    }

    public void success() {
        this.status = "SUCCESS";
        touch();
    }

    private void mustBe(String expected) {
        if (!expected.equals(this.status)) throw new AppException(ResponseCode.REFUND_STATUS_INVALID.getCode(), "退单状态不允许");
    }

    private void touch() { this.updateTime = Instant.now().getEpochSecond(); }
}
