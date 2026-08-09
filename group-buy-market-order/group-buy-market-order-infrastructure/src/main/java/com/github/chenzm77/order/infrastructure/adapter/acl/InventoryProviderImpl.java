package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.inventory.api.IInventoryService;
import com.github.chenzm77.inventory.api.dto.BindOrderInventoryRequestDTO;
import com.github.chenzm77.inventory.api.dto.CancelInventoryReservationRequestDTO;
import com.github.chenzm77.inventory.api.dto.LockInventoryCommandDTO;
import com.github.chenzm77.inventory.api.dto.LockInventoryResponseDTO;
import com.github.chenzm77.inventory.api.dto.MarkDeductionSuccessCommandDTO;
import com.github.chenzm77.inventory.api.dto.QueryStockRequestDTO;
import com.github.chenzm77.inventory.api.dto.ReserveInventoryRequestDTO;
import com.github.chenzm77.inventory.api.dto.ReserveInventoryResponseDTO;
import com.github.chenzm77.inventory.api.dto.StockResponseDTO;
import com.github.chenzm77.order.domain.acl.InventoryProvider;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

@Component
public class InventoryProviderImpl implements InventoryProvider {

    @DubboReference(version = "1.0.0", check = false)
    private IInventoryService inventoryService;

    @Override
    public Long lockInventory(String requestId, Long skuId, Long activityId, Integer quantity) {
        LockInventoryCommandDTO req = LockInventoryCommandDTO.builder()
                .requestId(requestId).skuId(skuId).activityId(activityId).quantity(quantity).build();
        LockInventoryResponseDTO resp = inventoryService.lockInventory(req);
        return resp.getDeductionId();
    }

    @Override
    public Long reserveInventory(String requestId, Long skuId, Long activityId, Integer quantity) {
        ReserveInventoryResponseDTO resp = inventoryService.reserveInventory(
                ReserveInventoryRequestDTO.builder()
                        .requestId(requestId).skuId(skuId).activityId(activityId).quantity(quantity).build());
        return resp.getOrderInventoryId();
    }

    @Override
    public void markDeductionSuccess(String requestId, Long orderId) {
        inventoryService.markDeductionSuccess(
                MarkDeductionSuccessCommandDTO.builder().requestId(requestId).orderId(orderId).build());
    }

    @Override
    public void bindOrderInventory(String requestId, Long orderId) {
        inventoryService.bindOrderInventory(
                BindOrderInventoryRequestDTO.builder().requestId(requestId).orderId(orderId).build());
    }

    @Override
    public void cancelInventoryReservation(String requestId, String reason) {
        inventoryService.cancelInventoryReservation(
                CancelInventoryReservationRequestDTO.builder().requestId(requestId).reason(reason).build());
    }

    @Override
    public StockInfo queryStock(Long skuId, Long activityId) {
        StockResponseDTO d = inventoryService.queryStock(
                QueryStockRequestDTO.builder().skuId(skuId).activityId(activityId).build());
        return StockInfo.builder()
                .availableStock(d.getAvailableStock())
                .availableQuota(d.getAvailableQuota())
                .build();
    }
}
