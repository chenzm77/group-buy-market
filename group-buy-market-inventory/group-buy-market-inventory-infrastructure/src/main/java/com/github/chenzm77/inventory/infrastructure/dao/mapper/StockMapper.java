package com.github.chenzm77.inventory.infrastructure.dao.mapper;

import com.github.chenzm77.inventory.infrastructure.dao.po.StockPO;
import org.apache.ibatis.annotations.Param;

public interface StockMapper {

    StockPO selectBySkuId(Long skuId);

    /** 批量查询库存 */
    java.util.List<StockPO> selectBySkuIds(@org.apache.ibatis.annotations.Param("skuIds") java.util.List<Long> skuIds);

    void insert(StockPO po);

    void setTotalStock(@Param("skuId") Long skuId, @Param("totalStock") int totalStock,
                       @Param("updateTime") long updateTime);

    /** CAS: available = available - quantity, locked = locked + quantity, WHERE available >= quantity */
    int updateLockStock(@Param("skuId") Long skuId, @Param("quantity") Integer quantity);

    /** CAS: locked = locked - quantity, sold = sold + quantity, WHERE locked >= quantity */
    int updateConfirmStock(@Param("skuId") Long skuId, @Param("quantity") Integer quantity);

    /** CAS: locked = locked - quantity, available = available + quantity, WHERE locked >= quantity */
    int updateReleaseStock(@Param("skuId") Long skuId, @Param("quantity") Integer quantity);

    /** CAS: sold = sold - quantity, available = available + quantity, WHERE sold >= quantity */
    int updateRefundStock(@Param("skuId") Long skuId, @Param("quantity") Integer quantity);
    int updateReturnedStockUnavailable(@Param("skuId") Long skuId, @Param("quantity") Integer quantity,
                                       @Param("sold") boolean sold);
}
