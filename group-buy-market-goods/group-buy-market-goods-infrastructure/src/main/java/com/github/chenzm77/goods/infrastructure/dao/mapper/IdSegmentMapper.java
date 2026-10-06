package com.github.chenzm77.goods.infrastructure.dao.mapper;

import com.github.chenzm77.goods.infrastructure.dao.po.IdSegmentPO;
import org.apache.ibatis.annotations.Param;

public interface IdSegmentMapper {
    IdSegmentPO selectByBizTagForUpdate(@Param("bizTag") String bizTag);

    int updateMaxId(@Param("bizTag") String bizTag,
                    @Param("oldMaxId") Long oldMaxId,
                    @Param("newMaxId") Long newMaxId);
}
