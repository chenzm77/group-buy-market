package com.github.chenzm77.inventory.infrastructure.dao;

import com.github.chenzm77.inventory.infrastructure.dao.po.InventoryDeductionPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface InventoryDeductionMapper {

    InventoryDeductionPO selectByRequestId(String requestId);

    InventoryDeductionPO selectById(Long id);

    void insert(InventoryDeductionPO po);

    void updateStatus(@Param("id") Long id, @Param("status") String status, @Param("orderId") Long orderId);

    List<InventoryDeductionPO> selectProcessingTimeout(@Param("status") String status, @Param("timeoutSeconds") long timeoutSeconds);
}
