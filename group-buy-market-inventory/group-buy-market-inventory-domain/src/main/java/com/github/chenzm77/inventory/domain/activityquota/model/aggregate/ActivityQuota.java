package com.github.chenzm77.inventory.domain.activityquota.model.aggregate;

import com.github.chenzm77.inventory.types.enums.ResponseCode;
import com.github.chenzm77.inventory.types.exception.AppException;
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
public class ActivityQuota implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    private Long activityId;
    private Long skuId;
    private Integer totalQuota;
    private Integer availableQuota;
    private Integer lockedQuota;
    private Integer usedQuota;
    private Long createTime;
    private Long updateTime;

    public void create() {
        long now = Instant.now().getEpochSecond();
        this.createTime = now;
        this.updateTime = now;
        this.availableQuota = totalQuota == null ? 0 : totalQuota;
        this.lockedQuota = 0;
        this.usedQuota = 0;
    }

    public void lock(Integer quantity) {
        if (quantity == null || quantity <= 0) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "扣减数量非法");
        }
        if (this.availableQuota < quantity) {
            throw new AppException(ResponseCode.QUOTA_INSUFFICIENT.getCode(), ResponseCode.QUOTA_INSUFFICIENT.getInfo());
        }
        this.availableQuota -= quantity;
        this.lockedQuota += quantity;
    }

    public void confirm(Integer quantity) {
        if (this.lockedQuota < quantity) {
            throw new AppException(ResponseCode.QUOTA_INSUFFICIENT.getCode(), "已锁限额不足");
        }
        this.lockedQuota -= quantity;
        this.usedQuota += quantity;
    }

    public void release(Integer quantity) {
        if (this.lockedQuota < quantity) {
            throw new AppException(ResponseCode.QUOTA_INSUFFICIENT.getCode(), "已锁限额不足");
        }
        this.lockedQuota -= quantity;
        this.availableQuota += quantity;
    }

    public void refund(Integer quantity) {
        if (this.usedQuota < quantity) {
            throw new AppException(ResponseCode.QUOTA_INSUFFICIENT.getCode(), "已用限额不足");
        }
        this.usedQuota -= quantity;
        this.availableQuota += quantity;
    }
}
