package com.github.chenzm77.groupbuy.infrastructure.dao;

import com.github.chenzm77.groupbuy.infrastructure.dao.po.MqOutboxPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface MqOutboxMapper {
    void insert(MqOutboxPO po);
    MqOutboxPO selectByMessageId(@Param("messageId") String messageId);
    int updateToSent(@Param("messageId") String messageId, @Param("sentTime") Long sentTime,
                     @Param("updateTime") Long updateTime);
    int updateRetry(@Param("messageId") String messageId, @Param("nextRetryTime") Long nextRetryTime,
                    @Param("lastError") String lastError, @Param("updateTime") Long updateTime);
    List<MqOutboxPO> selectPending(@Param("now") Long now, @Param("limit") int limit);
}
