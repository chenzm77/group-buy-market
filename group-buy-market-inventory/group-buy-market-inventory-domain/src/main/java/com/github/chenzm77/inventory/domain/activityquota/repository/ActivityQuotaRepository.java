package com.github.chenzm77.inventory.domain.activityquota.repository;

import com.github.chenzm77.inventory.domain.activityquota.model.aggregate.ActivityQuota;

public interface ActivityQuotaRepository {

    ActivityQuota findByActivityIdAndSkuId(Long activityId, Long skuId);

    /** 批量查询活动限额 */
    java.util.List<ActivityQuota> findByActivityIdAndSkuIds(Long activityId, java.util.List<Long> skuIds);

    void saveIfAbsent(ActivityQuota quota);

    int lockQuota(Long activityId, Long skuId, Integer quantity);

    int confirmQuota(Long activityId, Long skuId, Integer quantity);

    int releaseQuota(Long activityId, Long skuId, Integer quantity);

    int refundQuota(Long activityId, Long skuId, Integer quantity);
}
