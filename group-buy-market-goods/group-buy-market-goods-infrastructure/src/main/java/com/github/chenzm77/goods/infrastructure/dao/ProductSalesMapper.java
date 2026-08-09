package com.github.chenzm77.goods.infrastructure.dao;

import com.github.chenzm77.goods.infrastructure.dao.po.ProductSalesStatsPO;
import com.github.chenzm77.goods.infrastructure.dao.po.SalesEventLogPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ProductSalesMapper {

    ProductSalesStatsPO selectBySpuId(Long spuId);

    /** 不存在则插入，存在则按绝对值覆盖（version+1 由业务层控制） */
    int upsertStats(ProductSalesStatsPO po);

    int countEventLog(@Param("orderId") Long orderId, @Param("messageType") String messageType);

    void insertEventLog(SalesEventLogPO po);
}
