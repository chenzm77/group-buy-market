package com.github.chenzm77.goods.infrastructure.adapter.repository;

import com.github.chenzm77.goods.domain.activity.model.aggregate.Activity;
import com.github.chenzm77.goods.domain.activity.model.entity.ActivityItem;
import com.github.chenzm77.goods.domain.activity.model.vo.ScheduledActivityPrice;
import com.github.chenzm77.goods.domain.activity.repository.ActivityRepository;
import com.github.chenzm77.goods.infrastructure.dao.mapper.ActivityItemMapper;
import com.github.chenzm77.goods.infrastructure.dao.mapper.ActivityMapper;
import com.github.chenzm77.goods.infrastructure.dao.mapper.SpuMapper;
import com.github.chenzm77.goods.infrastructure.dao.po.ActivityItemPO;
import com.github.chenzm77.goods.infrastructure.dao.po.ActivityPO;
import org.springframework.stereotype.Repository;
import com.github.chenzm77.goods.infrastructure.util.segment.SegmentBizTag;
import com.github.chenzm77.goods.infrastructure.util.segment.SegmentIdGenerator;

import jakarta.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Repository
public class ActivityRepositoryImpl implements ActivityRepository {

    @Resource
    private ActivityMapper activityMapper;

    @Resource
    private ActivityItemMapper activityItemMapper;

    @Resource
    private SpuMapper spuMapper;

    @Resource
    private SegmentIdGenerator segmentIdGenerator;

    @Override
    public Activity findCurrentBySpuId(Long spuId) {
        ActivityPO po = activityMapper.selectCurrentBySpuId(spuId);
        return toEntity(po);
    }

    @Override
    public List<ScheduledActivityPrice> findScheduledPrices(Long spuId) {
        return activityMapper.selectScheduledPrices(spuId);
    }

    @Override
    public Activity findById(Long activityId) {
        ActivityPO po = activityMapper.selectById(activityId);
        return toEntity(po);
    }

    @Override
    public Activity findByCreationRequestId(String requestId) {
        return toEntity(activityMapper.selectByCreationRequestId(requestId));
    }

    @Override
    public boolean lockSpu(Long spuId) {
        return spuMapper.lockById(spuId) != null;
    }

    @Override
    public boolean hasOverlappingEnabledActivity(Activity activity) {
        return activityMapper.selectOverlappingEnabledId(activity.getSpuId(), activity.getId(), activity.getCreationRequestId(),
                activity.getStartTime(), activity.getEndTime()) != null;
    }

    @Override
    public void save(Activity activity) {
        if (activity.getId() == null) activity.setId(segmentIdGenerator.nextId(SegmentBizTag.ACTIVITY));
        activityMapper.insert(toPO(activity));
        if (activity.getItems() != null) {
            activity.getItems().forEach(item -> {
                item.setActivityId(activity.getId());
                activityItemMapper.insert(toPO(item));
            });
        }
    }

    @Override
    public boolean finishInitialization(Long activityId, int status) {
        return activityMapper.finishInitialization(activityId, Activity.INITIALIZING, status) == 1;
    }

    @Override
    public void update(Activity activity) {
        activityMapper.update(toPO(activity));
    }

    @Override
    public void delete(Long activityId) {
        activityMapper.deleteById(activityId);
    }

    @Override
    public void saveItem(ActivityItem item) {
        activityItemMapper.insert(toPO(item));
    }

    @Override
    public void updateItem(ActivityItem item) {
        activityItemMapper.update(toPO(item));
    }

    @Override
    public void deleteItem(Long activityId, Long skuId) {
        activityItemMapper.deleteByKey(activityId, skuId);
    }

    private Activity toEntity(ActivityPO po) {
        if (po == null) {
            return null;
        }
        List<ActivityItemPO> itemPOS = activityItemMapper.selectByActivityId(po.getId());
        return Activity.builder()
                .id(po.getId())
                .creationRequestId(po.getCreationRequestId())
                .creationFingerprint(po.getCreationFingerprint())
                .spuId(po.getSpuId())
                .name(po.getName())
                .startTime(po.getStartTime())
                .endTime(po.getEndTime())
                .groupSize(po.getGroupSize())
                .status(po.getStatus())
                .createTime(po.getCreateTime())
                .items(itemPOS == null ? Collections.emptyList() : itemPOS.stream().map(this::toEntity).collect(Collectors.toList()))
                .build();
    }

    private ActivityItem toEntity(ActivityItemPO po) {
        return ActivityItem.builder()
                .activityId(po.getActivityId())
                .skuId(po.getSkuId())
                .seckillPrice(po.getSeckillPrice())
                .createTime(po.getCreateTime())
                .build();
    }

    private ActivityPO toPO(Activity activity) {
        ActivityPO po = new ActivityPO();
        po.setId(activity.getId());
        po.setCreationRequestId(activity.getCreationRequestId());
        po.setCreationFingerprint(activity.getCreationFingerprint());
        po.setSpuId(activity.getSpuId());
        po.setName(activity.getName());
        po.setStartTime(activity.getStartTime());
        po.setEndTime(activity.getEndTime());
        po.setGroupSize(activity.getGroupSize());
        po.setStatus(activity.getStatus());
        po.setCreateTime(activity.getCreateTime());
        return po;
    }

    private ActivityItemPO toPO(ActivityItem item) {
        ActivityItemPO po = new ActivityItemPO();
        po.setActivityId(item.getActivityId());
        po.setSkuId(item.getSkuId());
        po.setSeckillPrice(item.getSeckillPrice());
        po.setCreateTime(item.getCreateTime());
        return po;
    }
}
