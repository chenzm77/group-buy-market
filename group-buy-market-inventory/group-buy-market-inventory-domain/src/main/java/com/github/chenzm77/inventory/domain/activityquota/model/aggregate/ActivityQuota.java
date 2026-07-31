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
}
