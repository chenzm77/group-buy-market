package com.github.chenzm77.order.infrastructure.dao;

import com.github.chenzm77.order.infrastructure.dao.po.MqOutboxPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface MqOutboxMapper {

    void insert(MqOutboxPO po);

    MqOutboxPO selectByMessageId(@Param("messageId") String messageId);

    /** PENDING → SENT（仅当仍为 PENDING 时成功，返回影响行数） */
    int updateToSent(@Param("messageId") String messageId,
                     @Param("sentTime") Long sentTime,
                     @Param("updateTime") Long updateTime);

    /** 保持 PENDING，累加 retry_count 并推进 next_retry_time（仅当仍为 PENDING 时成功） */
    int updateRetry(@Param("messageId") String messageId,
                    @Param("nextRetryTime") Long nextRetryTime,
                    @Param("lastError") String lastError,
                    @Param("updateTime") Long updateTime);

    List<MqOutboxPO> selectPending(@Param("now") Long now, @Param("limit") int limit);
}
