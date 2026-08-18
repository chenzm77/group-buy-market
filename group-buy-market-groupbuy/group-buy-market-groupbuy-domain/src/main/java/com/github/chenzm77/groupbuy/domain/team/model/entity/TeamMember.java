package com.github.chenzm77.groupbuy.domain.team.model.entity;

import com.github.chenzm77.groupbuy.types.common.Constants;
import lombok.AllArgsConstructor; import lombok.Builder; import lombok.Data; import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class TeamMember implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    private Long teamId;
    private Long activityId;
    private Long userId;
    private Long orderId;
    private String requestId;
    private String role;    // LEADER / MEMBER
    private String status;
    private Long createTime;
    private Long updateTime;
    private Long version;

    /** 占位后初始化（PENDING_ORDER） */
    public void init(String role) {
        long now = Instant.now().getEpochSecond();
        this.createTime = now;
        this.updateTime = now;
        this.role = role;
        this.status = Constants.MemberStatus.PENDING_ORDER;
        this.version = 0L;
    }

    /** 订单创建后绑定 orderId：PENDING_ORDER → WAIT_PAY */
    public void bindOrder(Long orderId) {
        this.orderId = orderId;
        this.status = Constants.MemberStatus.WAIT_PAY;
    }

    /** 支付成功：WAIT_PAY → GROUPING */
    public void markPaid() {
        this.status = Constants.MemberStatus.GROUPING;
    }

    /** 成团：GROUPING → GROUP_SUCCESS */
    public void markGroupSuccess() {
        this.status = Constants.MemberStatus.GROUP_SUCCESS;
    }

    /** 取消 */
    public void cancel() {
        this.status = Constants.MemberStatus.CANCELED;
    }

    /** 退款 */
    public void refund() {
        this.status = Constants.MemberStatus.REFUNDED;
    }

    public boolean isPaid() { return Constants.MemberStatus.GROUPING.equals(this.status); }
}
