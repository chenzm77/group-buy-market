package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.inventory.api.IInventoryService;
import com.github.chenzm77.inventory.api.dto.QueryStockRequestDTO;
import com.github.chenzm77.inventory.api.dto.StockResponseDTO;
import com.github.chenzm77.order.domain.acl.InventoryProvider;

import java.util.function.Supplier;

public class InventoryProviderImpl implements InventoryProvider {

    private final Supplier<IInventoryService> selectedInventoryService;

    public InventoryProviderImpl(Supplier<IInventoryService> selectedInventoryService) {
        this.selectedInventoryService = selectedInventoryService;
    }

    @Override
    public InventoryTryResult tryReserveOrderInventory(Long orderId, Long spuId, Long activityId,
                                                       java.util.List<InventoryItem> items) {
        java.util.List<com.github.chenzm77.inventory.api.dto.TryReserveOrderInventoryItemDTO> dtoItems =
                new java.util.ArrayList<>();
        for (InventoryItem item : items) {
            dtoItems.add(com.github.chenzm77.inventory.api.dto.TryReserveOrderInventoryItemDTO.builder()
                    .skuId(item.getSkuId()).quantity(item.getQuantity()).build());
        }
        var resp = selectedInventoryService.get().tryReserveOrderInventory(
                    com.github.chenzm77.inventory.api.dto.TryReserveOrderInventoryRequestDTO.builder()
                            .orderId(orderId).spuId(spuId).activityId(activityId).items(dtoItems).build());
        return InventoryTryResult.builder().orderId(resp.getOrderId()).status(resp.getStatus()).build();
    }

    @Override
    public StockInfo queryStock(Long skuId, Long activityId) {
        StockResponseDTO d = selectedInventoryService.get().queryStock(
                QueryStockRequestDTO.builder().skuId(skuId).activityId(activityId).build());
        return StockInfo.builder()
                .availableStock(d.getAvailableStock())
                .availableQuota(d.getAvailableQuota())
                .build();
    }

}
