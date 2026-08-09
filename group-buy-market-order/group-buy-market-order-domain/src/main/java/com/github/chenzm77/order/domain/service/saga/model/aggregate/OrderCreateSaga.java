package com.github.chenzm77.order.domain.service.saga.model.aggregate;

import com.github.chenzm77.order.types.common.Constants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;

/**
 * v2.1：订单创建 Saga 过程记录（以 requestId 唯一）。
 * 记录资源预留/绑定/补偿进度，支持崩溃恢复与 COMPENSATING 重试。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderCreateSaga implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    private String requestId;
    private Long orderId;
    private Long userId;
    private String orderType;
    private Long orderInventoryId;
    private Long teamId;
    private Long teamMemberId;
    private Long userCouponId;
    private String currentPhase;
    private String sagaStatus;
    private String requestFingerprint;
    private String lastError;
    private Integer retryCount;
    private Long version;
    private Long createTime;
    private Long updateTime;

    /** 初始：STARTED / STARTED */
    public void started() {
        long now = Instant.now().getEpochSecond();
        this.createTime = now;
        this.updateTime = now;
        this.currentPhase = Constants.SagaPhase.STARTED;
        this.sagaStatus = Constants.SagaStatus.STARTED;
        this.retryCount = 0;
    }

    public void markPhase(String phase) {
        this.currentPhase = phase;
        this.updateTime = Instant.now().getEpochSecond();
    }

    /** 完成：COMPLETED / COMPLETED */
    public void completed() {
        this.currentPhase = Constants.SagaPhase.COMPLETED;
        this.sagaStatus = Constants.SagaStatus.COMPLETED;
        this.updateTime = Instant.now().getEpochSecond();
    }

    /** 进入补偿：saga_status = COMPENSATING */
    public void startCompensate(String error) {
        this.currentPhase = Constants.SagaPhase.COMPENSATING;
        this.sagaStatus = Constants.SagaStatus.COMPENSATING;
        this.lastError = error;
        this.updateTime = Instant.now().getEpochSecond();
    }

    /** 补偿完成：COMPENSATED / COMPENSATED */
    public void compensated() {
        this.currentPhase = Constants.SagaPhase.COMPENSATED;
        this.sagaStatus = Constants.SagaStatus.COMPENSATED;
        this.updateTime = Instant.now().getEpochSecond();
    }

    /** 不可恢复业务错误：FAILED */
    public void failed(String error) {
        this.currentPhase = Constants.SagaPhase.FAILED;
        this.sagaStatus = Constants.SagaStatus.FAILED;
        this.lastError = error;
        this.updateTime = Instant.now().getEpochSecond();
    }

    public void retry() {
        this.retryCount = (this.retryCount == null ? 0 : this.retryCount) + 1;
        this.updateTime = Instant.now().getEpochSecond();
    }

    public boolean isCompleted() {
        return Constants.SagaStatus.COMPLETED.equals(this.sagaStatus);
    }

    public boolean isCompensating() {
        return Constants.SagaStatus.COMPENSATING.equals(this.sagaStatus);
    }
}
