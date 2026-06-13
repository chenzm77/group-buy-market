package com.github.chenzm77.inventory.infrastructure.dao;

import com.github.chenzm77.inventory.infrastructure.dao.po.StockLogPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface StockLogMapper {

    StockLogPO selectByBizKeyAndBizType(@Param("bizKey") String bizKey, @Param("bizType") String bizType);

    void insert(StockLogPO po);
}
