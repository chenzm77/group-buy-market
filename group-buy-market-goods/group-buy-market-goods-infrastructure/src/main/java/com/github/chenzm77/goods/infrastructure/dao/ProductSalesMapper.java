package com.github.chenzm77.goods.infrastructure.dao;

import com.github.chenzm77.goods.infrastructure.dao.po.ProductSalesStatsPO;
import com.github.chenzm77.goods.infrastructure.dao.po.SalesEventLogPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ProductSalesMapper {

    ProductSalesStatsPO selectBySpuId(Long spuId);

    /** 数据库原子累加，防止并发读改写丢失更新。 */
    int applyDelta(@Param("spuId") Long spuId,
                   @Param("effectiveDelta") Long effectiveDelta,
                   @Param("refundedDelta") Long refundedDelta,
                   @Param("updateTime") Long updateTime);

    int insertEventLog(SalesEventLogPO po);
}
