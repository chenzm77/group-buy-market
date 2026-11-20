package com.github.chenzm77.inventory.trigger.rpc;

import com.github.chenzm77.inventory.api.v1_0_0.IInventoryService;
import com.github.chenzm77.inventory.api.v1_0_0.dto.*;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import org.apache.dubbo.config.annotation.DubboService;
import com.github.chenzm77.inventory.trigger.Application;

import jakarta.annotation.Resource;
import java.util.List;

@DubboService(version = Application.SERVICE_VERSION)
public class InventoryServiceRpc implements IInventoryService {

    @Resource
    private InventoryApplicationService inventoryApplicationService;

    @Override
    public List<SaleableInventoryDTO> batchQuerySaleableInventory(List<Long> skuIds, Long activityId) {
        return inventoryApplicationService.batchQuerySaleableInventory(skuIds, activityId);
    }

    @Override
    public TryReserveOrderInventoryResponseDTO tryReserveOrderInventory(TryReserveOrderInventoryRequestDTO request) {
        return inventoryApplicationService.tryReserveOrderInventory(request);
    }

    @Override
    public InventoryReservationDTO queryOrderInventoryReservation(Long orderId) {
        return inventoryApplicationService.queryOrderInventoryReservation(orderId);
    }

    @Override
    public StockResponseDTO queryStock(QueryStockRequestDTO request) {
        return inventoryApplicationService.queryStock(request);
    }
}