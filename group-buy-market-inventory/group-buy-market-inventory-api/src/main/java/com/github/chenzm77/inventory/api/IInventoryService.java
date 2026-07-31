package com.github.chenzm77.inventory.api;

import com.github.chenzm77.inventory.api.dto.ConfirmInventoryCommandDTO;
import com.github.chenzm77.inventory.api.dto.LockInventoryCommandDTO;
import com.github.chenzm77.inventory.api.dto.LockInventoryResponseDTO;
import com.github.chenzm77.inventory.api.dto.MarkDeductionSuccessCommandDTO;
import com.github.chenzm77.inventory.api.dto.QueryStockRequestDTO;
import com.github.chenzm77.inventory.api.dto.RefundInventoryCommandDTO;
import com.github.chenzm77.inventory.api.dto.ReleaseInventoryCommandDTO;
import com.github.chenzm77.inventory.api.dto.StockResponseDTO;

/** Inventory RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IInventoryService {

    LockInventoryResponseDTO lockInventory(LockInventoryCommandDTO request);

    void markDeductionSuccess(MarkDeductionSuccessCommandDTO request);

    StockResponseDTO queryStock(QueryStockRequestDTO request);
}
