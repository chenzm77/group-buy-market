package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.inventory.api.v1_0_0.IInventoryService;
import com.github.chenzm77.inventory.api.v1_0_0.dto.QueryStockRequestDTO;
import com.github.chenzm77.inventory.api.v1_0_0.dto.StockResponseDTO;
import com.github.chenzm77.order.domain.acl.InventoryProvider;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

@Component
public class InventoryProviderImpl implements InventoryProvider {

    @DubboReference(version = IInventoryService.VERSION, check = false, timeout = 3000, retries = 1)
    private IInventoryService inventoryService;

    @Override
    public InventoryTryResult tryReserveOrderInventory(Long orderId, Long spuId, Long activityId,
                                                       java.util.List<InventoryItem> items) {
        java.util.List<com.github.chenzm77.inventory.api.v1_0_0.dto.TryReserveOrderInventoryItemDTO> dtoItems =
                new java.util.ArrayList<>();
        for (InventoryItem item : items) {
            dtoItems.add(com.github.chenzm77.inventory.api.v1_0_0.dto.TryReserveOrderInventoryItemDTO.builder()
                    .skuId(item.getSkuId()).quantity(item.getQuantity()).build());
        }
        var resp = inventoryService.tryReserveOrderInventory(
                    com.github.chenzm77.inventory.api.v1_0_0.dto.TryReserveOrderInventoryRequestDTO.builder()
                            .orderId(orderId).spuId(spuId).activityId(activityId).items(dtoItems).build());
        return InventoryTryResult.builder().orderId(resp.getOrderId()).status(resp.getStatus()).build();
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
