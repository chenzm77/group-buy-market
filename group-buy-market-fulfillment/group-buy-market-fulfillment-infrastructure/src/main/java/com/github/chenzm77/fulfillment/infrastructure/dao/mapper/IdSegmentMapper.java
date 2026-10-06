package com.github.chenzm77.fulfillment.infrastructure.dao.mapper;

import com.github.chenzm77.fulfillment.infrastructure.dao.po.IdSegmentPO;
import org.apache.ibatis.annotations.Param;

public interface IdSegmentMapper {
    IdSegmentPO selectByBizTagForUpdate(@Param("bizTag") String bizTag);
    int updateMaxId(@Param("bizTag") String bizTag,
                    @Param("oldMaxId") long oldMaxId,
                    @Param("newMaxId") long newMaxId);
}
