package com.github.chenzm77.inventory.infrastructure.dao;

import com.github.chenzm77.inventory.infrastructure.dao.po.StockPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface StockMapper {

    StockPO selectBySkuId(Long skuId);

    void insert(StockPO po);

    /** CAS: available = available - quantity, locked = locked + quantity, WHERE available >= quantity */
    int updateLockStock(@Param("skuId") Long skuId, @Param("quantity") Integer quantity);

    /** CAS: locked = locked - quantity, sold = sold + quantity, WHERE locked >= quantity */
    int updateConfirmStock(@Param("skuId") Long skuId, @Param("quantity") Integer quantity);

    /** CAS: locked = locked - quantity, available = available + quantity, WHERE locked >= quantity */
    int updateReleaseStock(@Param("skuId") Long skuId, @Param("quantity") Integer quantity);

    /** CAS: sold = sold - quantity, available = available + quantity, WHERE sold >= quantity */
    int updateRefundStock(@Param("skuId") Long skuId, @Param("quantity") Integer quantity);
}
