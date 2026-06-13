package com.github.chenzm77.inventory.api;

import com.github.chenzm77.inventory.api.dto.ConfirmInventoryCommandDTO;
import com.github.chenzm77.inventory.api.dto.LockInventoryCommandDTO;
import com.github.chenzm77.inventory.api.dto.LockInventoryResponseDTO;
import com.github.chenzm77.inventory.api.dto.MarkDeductionSuccessCommandDTO;
import com.github.chenzm77.inventory.api.dto.QueryStockRequestDTO;
import com.github.chenzm77.inventory.api.dto.RefundInventoryCommandDTO;
import com.github.chenzm77.inventory.api.dto.ReleaseInventoryCommandDTO;
import com.github.chenzm77.inventory.api.dto.StockResponseDTO;
import com.github.chenzm77.inventory.api.response.Response;

public interface IInventoryService {

    Response<LockInventoryResponseDTO> lockInventory(LockInventoryCommandDTO request);

    Response<Void> markDeductionSuccess(MarkDeductionSuccessCommandDTO request);

    Response<Void> confirmInventory(ConfirmInventoryCommandDTO request);

    Response<Void> releaseInventory(ReleaseInventoryCommandDTO request);

    Response<Void> refundInventory(RefundInventoryCommandDTO request);

    Response<StockResponseDTO> queryStock(QueryStockRequestDTO request);
}
