package com.github.chenzm77.inventory.trigger.rpc;

import com.github.chenzm77.inventory.api.IInventoryService;
import com.github.chenzm77.inventory.api.dto.*;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import org.apache.dubbo.config.annotation.DubboService;

import javax.annotation.Resource;

@DubboService(version = "1.0.0")
public class InventoryServiceRpc implements IInventoryService {

    @Resource
    private InventoryApplicationService inventoryApplicationService;

    @Override
    public java.util.List<SaleableInventoryDTO> batchQuerySaleableInventory(java.util.List<Long> skuIds, Long activityId) {
        return inventoryApplicationService.batchQuerySaleableInventory(skuIds, activityId);
    }

    @Override
    public ReserveInventoryResponseDTO reserveInventory(ReserveInventoryRequestDTO request) {
        return inventoryApplicationService.reserveInventory(request);
    }

    @Override
    public void bindOrderInventory(BindOrderInventoryRequestDTO request) {
        inventoryApplicationService.bindOrderInventory(request);
    }

    @Override
    public void cancelInventoryReservation(CancelInventoryReservationRequestDTO request) {
        inventoryApplicationService.cancelInventoryReservation(request);
    }

    @Override
    public InventoryReservationDTO queryInventoryReservation(QueryInventoryReservationRequestDTO request) {
        return inventoryApplicationService.queryInventoryReservation(request);
    }

    @Override
    public LockInventoryResponseDTO lockInventory(LockInventoryCommandDTO request) {
        return inventoryApplicationService.lockInventory(request);
    }

    @Override
    public void markDeductionSuccess(MarkDeductionSuccessCommandDTO request) {
        inventoryApplicationService.markDeductionSuccess(request);
    }

    @Override
    public StockResponseDTO queryStock(QueryStockRequestDTO request) {
        return inventoryApplicationService.queryStock(request);
    }
}
