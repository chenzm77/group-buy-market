package com.github.chenzm77.inventory.infrastructure.adapter.repository;

import com.github.chenzm77.inventory.domain.activityquota.model.aggregate.ActivityQuota;
import com.github.chenzm77.inventory.domain.activityquota.repository.ActivityQuotaRepository;
import com.github.chenzm77.inventory.infrastructure.dao.mapper.ActivityQuotaMapper;
import com.github.chenzm77.inventory.infrastructure.dao.po.ActivityQuotaPO;
import org.springframework.stereotype.Repository;

import javax.annotation.Resource;

@Repository
public class ActivityQuotaRepositoryImpl implements ActivityQuotaRepository {

    @Resource
    private ActivityQuotaMapper activityQuotaMapper;

    @Override
    public java.util.List<ActivityQuota> findByActivityIdAndSkuIds(Long activityId, java.util.List<Long> skuIds) {
        if (skuIds == null || skuIds.isEmpty()) return java.util.Collections.emptyList();
        return activityQuotaMapper.selectByActivityIdAndSkuIds(activityId, skuIds).stream().map(this::toEntity).collect(java.util.stream.Collectors.toList());
    }

    @Override
    public ActivityQuota findByActivityIdAndSkuId(Long activityId, Long skuId) {
        ActivityQuotaPO po = activityQuotaMapper.selectByActivityIdAndSkuId(activityId, skuId);
        return po == null ? null : toEntity(po);
    }

    @Override
    public void save(ActivityQuota quota) {
        activityQuotaMapper.insert(toPO(quota));
    }

    @Override
    public int lockQuota(Long activityId, Long skuId, Integer quantity) {
        return activityQuotaMapper.updateLockQuota(activityId, skuId, quantity);
    }

    @Override
    public int confirmQuota(Long activityId, Long skuId, Integer quantity) {
        return activityQuotaMapper.updateConfirmQuota(activityId, skuId, quantity);
    }

    @Override
    public int releaseQuota(Long activityId, Long skuId, Integer quantity) {
        return activityQuotaMapper.updateReleaseQuota(activityId, skuId, quantity);
    }

    @Override
    public int refundQuota(Long activityId, Long skuId, Integer quantity) {
        return activityQuotaMapper.updateRefundQuota(activityId, skuId, quantity);
    }

    private ActivityQuota toEntity(ActivityQuotaPO po) {
        return ActivityQuota.builder()
                .id(po.getId()).activityId(po.getActivityId()).skuId(po.getSkuId())
                .totalQuota(po.getTotalQuota()).availableQuota(po.getAvailableQuota())
                .lockedQuota(po.getLockedQuota()).usedQuota(po.getUsedQuota())
                .createTime(po.getCreateTime()).updateTime(po.getUpdateTime())
                .build();
    }

    private ActivityQuotaPO toPO(ActivityQuota quota) {
        ActivityQuotaPO po = new ActivityQuotaPO();
        po.setId(quota.getId());
        po.setActivityId(quota.getActivityId());
        po.setSkuId(quota.getSkuId());
        po.setTotalQuota(quota.getTotalQuota());
        po.setAvailableQuota(quota.getAvailableQuota());
        po.setLockedQuota(quota.getLockedQuota());
        po.setUsedQuota(quota.getUsedQuota());
        po.setCreateTime(quota.getCreateTime());
        po.setUpdateTime(quota.getUpdateTime());
        return po;
    }
}
