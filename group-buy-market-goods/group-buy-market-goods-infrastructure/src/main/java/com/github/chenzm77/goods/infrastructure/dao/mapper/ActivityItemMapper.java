package com.github.chenzm77.goods.infrastructure.dao.mapper;

import com.github.chenzm77.goods.infrastructure.dao.po.ActivityItemPO;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface ActivityItemMapper {
    List<ActivityItemPO> selectByActivityId(Long activityId);
    void insert(ActivityItemPO po);
    void update(ActivityItemPO po);
    void deleteByKey(@Param("activityId") Long activityId, @Param("skuId") Long skuId);
}
