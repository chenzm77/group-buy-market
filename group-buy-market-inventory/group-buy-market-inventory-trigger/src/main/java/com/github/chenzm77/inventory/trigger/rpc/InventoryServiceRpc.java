package com.github.chenzm77.inventory.trigger.rpc;

import com.github.chenzm77.inventory.api.IInventoryService;
import com.github.chenzm77.inventory.api.dto.*;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import jakarta.annotation.Resource;
import org.apache.dubbo.config.annotation.DubboService;

import java.util.List;

@DubboService(version = "1.0.0")
public class InventoryServiceRpc implements IInventoryService {

    @Resource
    private InventoryApplicationService inventoryApplicationService;

    @Override
    public List<SaleableInventoryDTO> batchQuerySaleableInventory(List<Long> skuIds, Long activityId) {
        return InventoryRpcAssembler.toSaleableInventory(
                inventoryApplicationService.batchQuerySaleableInventory(skuIds, activityId));
    }

    @Override
    public TryReserveOrderInventoryResponseDTO tryReserveOrderInventory(TryReserveOrderInventoryRequestDTO request) {
        return InventoryRpcAssembler.toReserveResponse(
                inventoryApplicationService.tryReserveOrderInventory(InventoryRpcAssembler.toReserveCommand(request)));
    }

    @Override
    public InventoryReservationDTO queryOrderInventoryReservation(Long orderId) {
        return InventoryRpcAssembler.toReservation(inventoryApplicationService.queryOrderInventoryReservation(orderId));
    }

    @Override
    public StockResponseDTO queryStock(QueryStockRequestDTO request) {
        return InventoryRpcAssembler.toStockResponse(
                inventoryApplicationService.queryStock(request.getSkuId(), request.getActivityId()));
    }
}
