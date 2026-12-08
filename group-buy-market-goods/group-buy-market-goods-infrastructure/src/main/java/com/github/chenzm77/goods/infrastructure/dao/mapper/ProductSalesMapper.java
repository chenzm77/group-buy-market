package com.github.chenzm77.goods.infrastructure.dao.mapper;

import com.github.chenzm77.goods.infrastructure.dao.po.ProductSalesStatsPO;
import com.github.chenzm77.goods.infrastructure.dao.po.SalesEventLogPO;
import org.apache.ibatis.annotations.Param;

public interface ProductSalesMapper {

    ProductSalesStatsPO selectBySpuId(Long spuId);

    /** 数据库原子累加，防止并发读改写丢失更新。 */
    int addSales(@Param("spuId") Long spuId,
                 @Param("quantity") long quantity,
                 @Param("updateTime") long updateTime);

    int insertEventLog(SalesEventLogPO po);
}
