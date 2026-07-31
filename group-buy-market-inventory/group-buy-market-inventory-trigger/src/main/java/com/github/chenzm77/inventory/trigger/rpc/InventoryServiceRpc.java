package com.github.chenzm77.inventory.trigger.rpc;

import com.github.chenzm77.inventory.api.IInventoryService;
import com.github.chenzm77.inventory.api.dto.ConfirmInventoryCommandDTO;
import com.github.chenzm77.inventory.api.dto.LockInventoryCommandDTO;
import com.github.chenzm77.inventory.api.dto.LockInventoryResponseDTO;
import com.github.chenzm77.inventory.api.dto.MarkDeductionSuccessCommandDTO;
import com.github.chenzm77.inventory.api.dto.QueryStockRequestDTO;
import com.github.chenzm77.inventory.api.dto.RefundInventoryCommandDTO;
import com.github.chenzm77.inventory.api.dto.ReleaseInventoryCommandDTO;
import com.github.chenzm77.inventory.api.dto.StockResponseDTO;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import org.apache.dubbo.config.annotation.DubboService;

import javax.annotation.Resource;

@DubboService(version = "1.0.0")
public class InventoryServiceRpc implements IInventoryService {

    @Resource
    private InventoryApplicationService inventoryApplicationService;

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
