package com.github.chenzm77.goods.domain.activity.service.impl;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.goods.domain.activity.model.aggregate.Activity;
import com.github.chenzm77.goods.domain.activity.model.entity.ActivityItem;
import com.github.chenzm77.goods.domain.activity.model.vo.ScheduledActivityPrice;
import com.github.chenzm77.goods.domain.activity.repository.ActivityRepository;
import com.github.chenzm77.goods.domain.activity.service.ActivityDomainService;
import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.service.ProductDomainService;
import com.github.chenzm77.goods.types.enums.ResponseCode;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import jakarta.annotation.Resource;

@Service
public class ActivityDomainServiceImpl implements ActivityDomainService {

    @Resource
    private ActivityRepository activityRepository;

    @Resource
    private ProductDomainService productDomainService;

    @Override
    public Activity getCurrentActivity(Long spuId) {
        return activityRepository.findCurrentBySpuId(spuId);
    }

    @Override
    public List<ScheduledActivityPrice> getScheduledPrices(Long spuId) {
        return activityRepository.findScheduledPrices(spuId);
    }

    @Override
    public Activity findByCreationRequestId(String requestId) {
        return activityRepository.findByCreationRequestId(requestId);
    }

    @Override
    public void createActivity(Activity activity, int finalStatus) {
        requireActivitySkus(activity.getSpuId(), activity.getItems(), finalStatus == 1);
        if (finalStatus == 1) {
            requireNonOverlappingWindow(activity);
        }
        activity.create();
        activity.getItems().forEach(item -> item.setCreateTime(activity.getCreateTime()));
        activityRepository.save(activity);
    }

    @Override
    public boolean finishInitialization(Long activityId, int status) {
        if (status == 1) {
            Activity activity = activityRepository.findById(activityId);
            if (activity == null || !activity.isInitializing()) {
                return false;
            }
            requireNonOverlappingWindow(activity);
        }
        return activityRepository.finishInitialization(activityId, status);
    }

    @Override
    public void updateActivity(Activity activity) {
        Activity existing = requireConfigurable(activity.getId(), activity.getSpuId());
        activity.setSpuId(existing.getSpuId());
        if (Integer.valueOf(1).equals(activity.getStatus())) {
            requireNonOverlappingWindow(activity);
        }
        activityRepository.update(activity);
    }

    @Override
    public Long deleteActivity(Long activityId) {
        Activity activity = requireConfigurable(activityId, null);
        activityRepository.delete(activityId);
        return activity.getSpuId();
    }

    @Override
    public void createActivityItem(ActivityItem item, Long spuId) {
        requireConfigurable(item.getActivityId(), spuId);
        requireActivitySkus(spuId, List.of(item), false);
        item.setCreateTime(Instant.now().getEpochSecond());
        activityRepository.saveItem(item);
    }

    @Override
    public Long updateActivityItem(ActivityItem item) {
        Activity activity = requireConfigurable(item.getActivityId(), null);
        activityRepository.updateItem(item);
        return activity.getSpuId();
    }

    @Override
    public Long deleteActivityItem(Long activityId, Long skuId) {
        Activity activity = requireConfigurable(activityId, null);
        activityRepository.deleteItem(activityId, skuId);
        return activity.getSpuId();
    }

    private void requireActivitySkus(Long spuId, List<ActivityItem> items, boolean enabling) {
        var skus = productDomainService.requireSpu(spuId).getSkus().stream()
                .collect(Collectors.toMap(Sku::getId, sku -> sku));
        boolean hasSaleableSku = false;
        for (ActivityItem item : items) {
            Sku sku = skus.get(item.getSkuId());
            if (sku == null) {
                throw new AppException(ResponseCode.SKU_NOT_FOUND.getCode(),
                        "SKU 不属于活动商品 skuId=" + item.getSkuId(), ResponseCode.SKU_NOT_FOUND.getCategory());
            }
            if (sku.isEnabled() && sku.getPrice() != null && sku.getPrice() > 0
                    && item.getSeckillPrice() != null && item.getSeckillPrice() > 0) {
                hasSaleableSku = true;
            }
        }
        if (enabling && !hasSaleableSku) {
            throw new AppException(ResponseCode.ACTIVITY_INVALID.getCode(), "启用活动至少需要一个可售 SKU",
                    ResponseCode.ACTIVITY_INVALID.getCategory());
        }
    }

    private void requireNonOverlappingWindow(Activity activity) {
        Activity.requireValidWindow(activity.getStartTime(), activity.getEndTime());
        // 同一 SPU 的活动启用按商品行串行，校验与写入在同一事务内。
        if (!activityRepository.lockSpu(activity.getSpuId())) {
            throw new AppException(ResponseCode.SPU_NOT_FOUND.getCode(), ResponseCode.SPU_NOT_FOUND.getInfo(),
                    ResponseCode.SPU_NOT_FOUND.getCategory());
        }
        if (activityRepository.hasOverlappingEnabledActivity(activity)) {
            throw new AppException(ResponseCode.ACTIVITY_INVALID.getCode(), "同一商品已有时间重叠的已启用拼团活动",
                    ResponseCode.ACTIVITY_INVALID.getCategory());
        }
    }

    private Activity requireConfigurable(Long activityId, Long spuId) {
        Activity activity = activityRepository.findById(activityId);
        if (activity == null || (spuId != null && !Objects.equals(spuId, activity.getSpuId()))) {
            throw new AppException(ResponseCode.ACTIVITY_NOT_FOUND.getCode(),
                    ResponseCode.ACTIVITY_NOT_FOUND.getInfo(), ResponseCode.ACTIVITY_NOT_FOUND.getCategory());
        }
        if (activity.isInitializing()) {
            throw new AppException(ResponseCode.PRODUCT_NOT_SALEABLE.getCode(),
                    "活动额度初始化中，请先重试创建活动", ResponseCode.PRODUCT_NOT_SALEABLE.getCategory());
        }
        return activity;
    }
}
