package com.github.chenzm77.order.app.process.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.Objects;

/**
 * 订单创建流程状态（应用流程状态，非领域聚合）。
        * 状态：TRYING/COMMITTED/ABORTED（两个终态不可互转）。
        * 记录 requestId/orderId/指纹/价格快照/ownerToken/租约/决定期限。
        */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderCreationProcessState implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String TRYING = "TRYING";
    public static final String COMMITTED = "COMMITTED";
    public static final String ABORTED = "ABORTED";

    private String requestId;
    private Long orderId;
    private Long userId;
    private String orderType;
    private Long userCouponId;
    private String groupAction;
    private Long targetTeamId;
    private String requestFingerprint;
    private String requestSnapshotJson;
    private String priceSnapshotJson;
    private String addressSnapshotJson;
    private Long payableAmount;
    /** epoch 毫秒 */
    private Long quoteExpireAt;
    private String status;
    private String ownerToken;
    /** epoch 秒 */
    private Long leaseUntil;
    /** epoch 秒 */
    private Long decisionDeadline;
    private Long lastProgressAt;
    private String failureCode;
    private String failureReason;
    private String lastTechnicalError;
    private Integer retryCount;
    private Long version;
    private Long createTime;
    private Long updateTime;

    public boolean isTrying() {
        return TRYING.equals(status);
    }

    public boolean isCommitted() {
        return COMMITTED.equals(status);
    }

    public boolean isAborted() {
        return ABORTED.equals(status);
    }

    public boolean assertSameUserAndFingerprint(Long userId, String fingerprint) {
        return Objects.equals(this.userId, userId) && Objects.equals(this.requestFingerprint, fingerprint);
    }

    public boolean hasValidLease(long nowSeconds) {
        return leaseUntil != null && leaseUntil > nowSeconds;
    }

    public boolean isDecisionExpired(long nowSeconds) {
        return decisionDeadline != null && decisionDeadline <= nowSeconds;
    }

    public boolean isOwnedBy(String token) {
        return ownerToken != null && ownerToken.equals(token);
    }

    /** 过期租约且超过决定期限才可被后台接管（RecoveryJob） */
    public boolean canBeRecovered(long nowSeconds) {
        return isTrying()
                && (leaseUntil == null || leaseUntil < nowSeconds)
                && decisionDeadline != null && decisionDeadline <= nowSeconds;
    }
}
