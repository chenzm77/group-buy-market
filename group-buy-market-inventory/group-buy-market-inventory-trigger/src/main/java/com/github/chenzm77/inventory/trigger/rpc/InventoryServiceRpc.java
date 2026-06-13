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
import com.github.chenzm77.inventory.api.response.Response;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.types.enums.ResponseCode;
import com.github.chenzm77.inventory.types.exception.AppException;
import org.apache.dubbo.config.annotation.DubboService;

import javax.annotation.Resource;

@DubboService(version = "1.0.0")
public class InventoryServiceRpc implements IInventoryService {

    @Resource
    private InventoryApplicationService inventoryApplicationService;

    @Override
    public Response<LockInventoryResponseDTO> lockInventory(LockInventoryCommandDTO request) {
        try {
            return Response.success(inventoryApplicationService.lockInventory(request));
        } catch (AppException e) {
            return Response.fail(e.getCode(), e.getMessage());
        } catch (Exception e) {
            return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo());
        }
    }

    @Override
    public Response<Void> markDeductionSuccess(MarkDeductionSuccessCommandDTO request) {
        return execute(() -> inventoryApplicationService.markDeductionSuccess(request));
    }

    @Override
    public Response<Void> confirmInventory(ConfirmInventoryCommandDTO request) {
        return execute(() -> inventoryApplicationService.confirmInventory(request));
    }

    @Override
    public Response<Void> releaseInventory(ReleaseInventoryCommandDTO request) {
        return execute(() -> inventoryApplicationService.releaseInventory(request));
    }

    @Override
    public Response<Void> refundInventory(RefundInventoryCommandDTO request) {
        return execute(() -> inventoryApplicationService.refundInventory(request));
    }

    @Override
    public Response<StockResponseDTO> queryStock(QueryStockRequestDTO request) {
        try {
            return Response.success(inventoryApplicationService.queryStock(request));
        } catch (AppException e) {
            return Response.fail(e.getCode(), e.getMessage());
        } catch (Exception e) {
            return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo());
        }
    }

    private Response<Void> execute(Command cmd) {
        try {
            cmd.execute();
            return Response.success(null);
        } catch (AppException e) {
            return Response.fail(e.getCode(), e.getMessage());
        } catch (Exception e) {
            return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo());
        }
    }

    @FunctionalInterface
    private interface Command {
        void execute();
    }
}
