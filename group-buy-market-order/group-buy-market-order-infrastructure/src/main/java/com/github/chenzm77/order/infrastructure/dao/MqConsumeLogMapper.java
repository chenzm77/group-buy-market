package com.github.chenzm77.order.infrastructure.dao;

import com.github.chenzm77.order.infrastructure.dao.po.MqConsumeLogPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface MqConsumeLogMapper {

    MqConsumeLogPO selectByGroupAndMessageId(@Param("consumerGroup") String consumerGroup,
                                             @Param("messageId") String messageId);

    /** INSERT IGNORE：唯一键冲突返回 0（幂等入口） */
    int insertIgnore(MqConsumeLogPO po);

    int updateStatus(@Param("id") Long id,
                     @Param("fromStatus") String fromStatus,
                     @Param("toStatus") String toStatus,
                     @Param("lastError") String lastError,
                     @Param("updateTime") Long updateTime);
}
