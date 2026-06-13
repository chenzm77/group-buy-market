package com.github.chenzm77.inventory.infrastructure.adapter.repository;

import com.github.chenzm77.inventory.domain.deduction.model.aggregate.InventoryDeduction;
import com.github.chenzm77.inventory.domain.deduction.repository.InventoryDeductionRepository;
import com.github.chenzm77.inventory.infrastructure.dao.InventoryDeductionMapper;
import com.github.chenzm77.inventory.infrastructure.dao.po.InventoryDeductionPO;
import com.github.chenzm77.inventory.types.common.Constants;
import org.springframework.stereotype.Repository;

import javax.annotation.Resource;
import java.util.List;
import java.util.stream.Collectors;

@Repository
public class InventoryDeductionRepositoryImpl implements InventoryDeductionRepository {

    @Resource
    private InventoryDeductionMapper deductionMapper;

    @Override
    public InventoryDeduction findByRequestId(String requestId) {
        InventoryDeductionPO po = deductionMapper.selectByRequestId(requestId);
        return po == null ? null : toEntity(po);
    }

    @Override
    public void save(InventoryDeduction deduction) {
        deductionMapper.insert(toPO(deduction));
    }

    @Override
    public void updateStatus(Long id, String status, Long orderId) {
        deductionMapper.updateStatus(id, status, orderId);
    }

    @Override
    public List<InventoryDeduction> findProcessingTimeout(long timeoutSeconds) {
        List<InventoryDeductionPO> pos = deductionMapper.selectProcessingTimeout(Constants.DeductionStatus.PROCESSING, timeoutSeconds);
        return pos.stream().map(this::toEntity).collect(Collectors.toList());
    }

    private InventoryDeduction toEntity(InventoryDeductionPO po) {
        return InventoryDeduction.builder()
                .id(po.getId()).requestId(po.getRequestId()).orderId(po.getOrderId())
                .skuId(po.getSkuId()).activityId(po.getActivityId()).quantity(po.getQuantity())
                .status(po.getStatus()).createTime(po.getCreateTime()).updateTime(po.getUpdateTime())
                .build();
    }

    private InventoryDeductionPO toPO(InventoryDeduction d) {
        InventoryDeductionPO po = new InventoryDeductionPO();
        po.setId(d.getId());
        po.setRequestId(d.getRequestId());
        po.setOrderId(d.getOrderId());
        po.setSkuId(d.getSkuId());
        po.setActivityId(d.getActivityId());
        po.setQuantity(d.getQuantity());
        po.setStatus(d.getStatus());
        po.setCreateTime(d.getCreateTime());
        po.setUpdateTime(d.getUpdateTime());
        return po;
    }
}
