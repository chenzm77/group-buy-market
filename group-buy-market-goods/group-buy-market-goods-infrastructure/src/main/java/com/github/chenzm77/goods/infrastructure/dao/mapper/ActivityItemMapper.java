package com.github.chenzm77.goods.infrastructure.dao.mapper;

import com.github.chenzm77.goods.infrastructure.dao.po.ActivityItemPO;

import java.util.List;

public interface ActivityItemMapper {
    List<ActivityItemPO> selectByActivityId(Long activityId);
    void insert(ActivityItemPO po);
    void update(ActivityItemPO po);
    void deleteById(Long id);
}
