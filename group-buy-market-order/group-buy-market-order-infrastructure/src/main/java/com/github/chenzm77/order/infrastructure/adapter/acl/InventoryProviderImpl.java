package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.inventory.api.IInventoryService;
import com.github.chenzm77.inventory.api.dto.LockInventoryCommandDTO;
import com.github.chenzm77.inventory.api.dto.MarkDeductionSuccessCommandDTO;
import com.github.chenzm77.inventory.api.dto.ReleaseInventoryCommandDTO;
import com.github.chenzm77.order.domain.acl.InventoryProvider;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.order.types.exception.AppException;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

@Component
public class InventoryProviderImpl implements InventoryProvider {

    @DubboReference(version = "1.0.0")
    private IInventoryService inventoryService;

    @Override
    public Long lockInventory(String requestId, Long skuId, Long activityId, Integer quantity) {
        LockInventoryCommandDTO req = LockInventoryCommandDTO.builder()
                .requestId(requestId).skuId(skuId)
                .activityId(activityId).quantity(quantity).build();
        var resp = inventoryService.lockInventory(req);
        if (!ResponseCode.SUCCESS.getCode().equals(resp.getCode())) {
            throw new AppException(resp.getCode(), resp.getMsg());
        }
        return resp.getData().getDeductionId();
    }

    @Override
    public void markDeductionSuccess(String requestId, Long orderId) {
        inventoryService.markDeductionSuccess(
                MarkDeductionSuccessCommandDTO.builder()
                        .requestId(requestId).orderId(orderId).build());
    }

    @Override
    public void releaseInventory(Long orderId, Long skuId, Long activityId, Integer quantity) {
        inventoryService.releaseInventory(
                ReleaseInventoryCommandDTO.builder()
                        .orderId(orderId).skuId(skuId)
                        .activityId(activityId).quantity(quantity).build());
    }
}
