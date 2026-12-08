package com.github.chenzm77.inventory.trigger.rpc;

import com.github.chenzm77.inventory.api.IInventoryService;
import com.github.chenzm77.inventory.api.dto.*;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import org.apache.dubbo.config.annotation.DubboService;
import com.github.chenzm77.inventory.trigger.Application;

import jakarta.annotation.Resource;
import java.util.List;
import java.util.Map;

@DubboService(version = Application.SERVICE_VERSION)
public class InventoryServiceRpc implements IInventoryService {

    @Resource
    private InventoryApplicationService inventoryApplicationService;

    @Override
    public StockResponseDTO setSkuStock(SetSkuStockCommandDTO request) {
        return inventoryApplicationService.setSkuStock(request);
    }

    @Override
    public List<SaleableInventoryDTO> batchQuerySaleableInventory(List<Long> skuIds, Long activityId) {
        return inventoryApplicationService.batchQuerySaleableInventory(skuIds, activityId);
    }

    @Override
    public void initializeActivityQuotas(Long activityId, Map<Long, Integer> quotas) {
        inventoryApplicationService.initializeActivityQuotas(activityId, quotas);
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
