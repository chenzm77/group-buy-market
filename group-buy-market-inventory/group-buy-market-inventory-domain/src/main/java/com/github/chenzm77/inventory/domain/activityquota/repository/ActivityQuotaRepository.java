package com.github.chenzm77.inventory.domain.activityquota.repository;

import com.github.chenzm77.inventory.domain.activityquota.model.aggregate.ActivityQuota;

public interface ActivityQuotaRepository {

    ActivityQuota findByActivityIdAndSkuId(Long activityId, Long skuId);

    void save(ActivityQuota quota);

    int lockQuota(Long activityId, Long skuId, Integer quantity);

    int confirmQuota(Long activityId, Long skuId, Integer quantity);

    int releaseQuota(Long activityId, Long skuId, Integer quantity);

    int refundQuota(Long activityId, Long skuId, Integer quantity);
}
