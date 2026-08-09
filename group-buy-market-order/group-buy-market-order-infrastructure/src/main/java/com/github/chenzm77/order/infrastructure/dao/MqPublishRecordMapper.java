package com.github.chenzm77.order.infrastructure.dao;

import com.github.chenzm77.order.infrastructure.dao.po.MqPublishRecordPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface MqPublishRecordMapper {

    MqPublishRecordPO selectByMessageId(@Param("messageId") String messageId);

    void insert(MqPublishRecordPO po);

    int updateStatus(@Param("messageId") String messageId,
                     @Param("fromStatus") String fromStatus,
                     @Param("toStatus") String toStatus,
                     @Param("lastError") String lastError,
                     @Param("updateTime") Long updateTime);

    List<MqPublishRecordPO> selectPending(@Param("statuses") List<String> statuses,
                                          @Param("beforeRetryTime") Long beforeRetryTime,
                                          @Param("limit") int limit);
}
