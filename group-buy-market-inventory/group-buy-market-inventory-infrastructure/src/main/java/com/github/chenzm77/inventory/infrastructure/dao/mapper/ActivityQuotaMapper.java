package com.github.chenzm77.inventory.infrastructure.dao.mapper;

import com.github.chenzm77.inventory.infrastructure.dao.po.ActivityQuotaPO;
import org.apache.ibatis.annotations.Param;

public interface ActivityQuotaMapper {

    ActivityQuotaPO selectByActivityIdAndSkuId(@Param("activityId") Long activityId, @Param("skuId") Long skuId);

    /** 批量查询活动限额 */
    java.util.List<ActivityQuotaPO> selectByActivityIdAndSkuIds(@Param("activityId") Long activityId, @Param("skuIds") java.util.List<Long> skuIds);

    void insertIfAbsent(ActivityQuotaPO po);

    int updateLockQuota(@Param("activityId") Long activityId, @Param("skuId") Long skuId, @Param("quantity") Integer quantity);

    int updateConfirmQuota(@Param("activityId") Long activityId, @Param("skuId") Long skuId, @Param("quantity") Integer quantity);

    int updateReleaseQuota(@Param("activityId") Long activityId, @Param("skuId") Long skuId, @Param("quantity") Integer quantity);

    int updateRefundQuota(@Param("activityId") Long activityId, @Param("skuId") Long skuId, @Param("quantity") Integer quantity);
}
