package com.github.chenzm77.groupbuy.domain.team.model.aggregate;

import com.github.chenzm77.groupbuy.types.common.Constants;
import com.github.chenzm77.groupbuy.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.AllArgsConstructor; import lombok.Builder; import lombok.Data; import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class GroupTeam implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    private Long activityId;
    private Long spuId;
    private Long leaderUserId;
    private Integer targetCount;
    private Integer lockedCount;
    private Integer paidCount;
    private Integer refundCount;
    private Integer hasRefundAfterSuccess;
    private String status;
    private Long expireTime;
    private Long createTime;
    private Long updateTime;
    private Long version;

    /** 开团初始化 */
    public void open(Long expireSeconds) {
        long now = Instant.now().getEpochSecond();
        this.createTime = now;
        this.updateTime = now;
        this.lockedCount = 1;
        this.paidCount = 0;
        this.refundCount = 0;
        this.hasRefundAfterSuccess = 0;
        this.status = Constants.TeamStatus.WAIT_LEADER_ORDER;
        this.expireTime = now + (expireSeconds == null ? 900 : expireSeconds);
        this.version = 0L;
    }

    /** CAS 占位：lockedCount + 1 */
    public void occupySeat() {
        if (this.lockedCount >= this.targetCount) {
            throw new AppException(
                    ResponseCode.TEAM_FULL.getCode(),
                    ResponseCode.TEAM_FULL.getInfo(),
                    ResponseCode.TEAM_FULL.getCategory());
        }
        this.lockedCount += 1;
    }

    /** 团转为 FORMING（首个成员订单创建后） */
    public void toForming() {
        if (!Constants.TeamStatus.WAIT_LEADER_ORDER.equals(this.status)) {
            return;
        }
        this.status = Constants.TeamStatus.FORMING;
    }

    /** 成员支付成功：paidCount + 1 */
    public void memberPaid() {
        if (!isForming() || paidCount >= lockedCount) {
            throw new IllegalStateException("团没有可确认支付的占位");
        }
        this.paidCount += 1;
        if (this.paidCount.equals(this.targetCount)) {
            this.status = Constants.TeamStatus.SUCCESS;
        }
    }

    /** 成团后退款成员计数 */
    public void memberRefundAfterSuccess() {
        this.refundCount += 1;
        this.hasRefundAfterSuccess = 1;
    }

    /** 团超时失败 */
    public void timeout() {
        if (Constants.TeamStatus.SUCCESS.equals(this.status)) {
            return; // 已成功不超时
        }
        this.status = Constants.TeamStatus.FAILED_TIMEOUT;
    }

    /** 团长下单失败取消 */
    public void cancel() {
        this.status = Constants.TeamStatus.CANCELED;
    }

    public boolean isSuccess() {
        return Constants.TeamStatus.SUCCESS.equals(this.status);
    }
    public boolean isForming() {
        return Constants.TeamStatus.FORMING.equals(status);
    }

    public boolean hasExpired(long now) {
        return expireTime != null && expireTime <= now;
    }

    public boolean isJoinable(long now) {
        return isForming() && expireTime != null && !hasExpired(now) && lockedCount < targetCount;
    }

    public int remainingPayments() {
        return targetCount - paidCount;
    }

    public void releaseSeat(boolean paid) {
        if (lockedCount <= 0 || (paid ? paidCount <= 0 : lockedCount <= paidCount)) {
            throw new IllegalStateException("没有可归还的团位");
        }
        lockedCount--;
        if (paid) paidCount--;
    }

    public int remainingCount() {
        return this.targetCount - this.lockedCount;
    }
}
