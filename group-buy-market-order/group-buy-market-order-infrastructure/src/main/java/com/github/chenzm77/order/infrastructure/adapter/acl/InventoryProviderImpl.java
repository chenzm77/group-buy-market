package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.inventory.api.IInventoryService;
import com.github.chenzm77.inventory.api.dto.QueryStockRequestDTO;
import com.github.chenzm77.inventory.api.dto.StockResponseDTO;
import com.github.chenzm77.inventory.api.dto.TryReserveOrderInventoryItemDTO;
import com.github.chenzm77.inventory.api.dto.TryReserveOrderInventoryRequestDTO;
import com.github.chenzm77.order.app.acl.InventoryProvider;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

public class InventoryProviderImpl implements InventoryProvider {

    private final Supplier<IInventoryService> selectedInventoryService;

    public InventoryProviderImpl(Supplier<IInventoryService> selectedInventoryService) {
        this.selectedInventoryService = selectedInventoryService;
    }

    @Override
    public CompletableFuture<InventoryTryResult> tryReserveOrderInventoryAsync(
            Long orderId, Long spuId, Long activityId, List<InventoryItem> items) {
        List<TryReserveOrderInventoryItemDTO> dtoItems = new ArrayList<>(items.size());
        for (InventoryItem item : items) {
            dtoItems.add(TryReserveOrderInventoryItemDTO.builder()
                    .skuId(item.getSkuId()).quantity(item.getQuantity()).build());
        }
        var request = TryReserveOrderInventoryRequestDTO.builder()
                .orderId(orderId).spuId(spuId).activityId(activityId).items(dtoItems).build();
        IInventoryService inventoryService = selectedInventoryService.get();
        return DubboAsyncCall.invoke(() -> inventoryService.tryReserveOrderInventory(request),
                response -> InventoryTryResult.builder()
                        .orderId(response.getOrderId()).status(response.getStatus()).build());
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
