package com.github.chenzm77.inventory.domain.deduction.model.aggregate;

import com.github.chenzm77.inventory.types.common.Constants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InventoryDeduction implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    private String requestId;
    private Long orderId;
    private Long skuId;
    private Long activityId;
    private Integer quantity;
    private String status;
    private Long createTime;
    private Long updateTime;

    public void create() {
        this.createTime = Instant.now().getEpochSecond();
        this.updateTime = this.createTime;
        this.status = Constants.DeductionStatus.PROCESSING;
    }

    public void markSuccess(Long orderId) {
        this.orderId = orderId;
        this.status = Constants.DeductionStatus.SUCCESS;
        this.updateTime = Instant.now().getEpochSecond();
    }

    public void markCompensated() {
        this.status = Constants.DeductionStatus.COMPENSATED;
        this.updateTime = Instant.now().getEpochSecond();
    }

    public boolean isProcessing() {
        return Constants.DeductionStatus.PROCESSING.equals(this.status);
    }

    public boolean isSuccess() {
        return Constants.DeductionStatus.SUCCESS.equals(this.status);
    }

    public boolean isProcessingExpired(long timeoutSeconds) {
        if (!isProcessing()) return false;
        long now = Instant.now().getEpochSecond();
        return now - this.createTime > timeoutSeconds;
    }
}
