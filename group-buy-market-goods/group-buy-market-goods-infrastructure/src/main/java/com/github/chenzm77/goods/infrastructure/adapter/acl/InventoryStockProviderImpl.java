package com.github.chenzm77.goods.infrastructure.adapter.acl;

import com.github.chenzm77.goods.domain.acl.InventoryStockProvider;
import com.github.chenzm77.goods.domain.product.model.vo.SaleableInventoryVO;
import com.github.chenzm77.inventory.api.IInventoryService;
import com.github.chenzm77.inventory.api.dto.SaleableInventoryDTO;
import io.opentelemetry.context.Context;
import org.apache.dubbo.rpc.RpcContext;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public class InventoryStockProviderImpl implements InventoryStockProvider {

    private final Supplier<IInventoryService> selectedInventoryService;

    public InventoryStockProviderImpl(Supplier<IInventoryService> selectedInventoryService) {
        this.selectedInventoryService = selectedInventoryService;
    }

    @Override
    public void initializeActivityQuotas(Long activityId, Map<Long, Integer> quotas) {
        selectedInventoryService.get().initializeActivityQuotas(activityId, quotas);
    }

    @Override
    public CompletableFuture<List<SaleableInventoryVO>> batchQuerySaleableInventoryAsync(
            List<Long> skuIds, Long activityId) {
        Context requestContext = Context.current();
        CompletableFuture<List<SaleableInventoryDTO>> response;
        try {
            IInventoryService inventoryService = selectedInventoryService.get();
            response = RpcContext.getServiceContext().asyncCall(
                    () -> inventoryService.batchQuerySaleableInventory(skuIds, activityId));
        } catch (RuntimeException error) {
            return CompletableFuture.failedFuture(error);
        }
        return response.thenApply(requestContext.wrapFunction(this::toDomain));
    }

    private List<SaleableInventoryVO> toDomain(List<SaleableInventoryDTO> list) {
        if (list == null) {
            return Collections.emptyList();
        }
        return list.stream()
                .map(d -> SaleableInventoryVO.builder()
                        .skuId(d.getSkuId())
                        .availableStock(d.getAvailableStock())
                        .lockedStock(d.getLockedStock())
                        .soldStock(d.getSoldStock())
                        .activityId(d.getActivityId())
                        .availableQuota(d.getAvailableQuota())
                        .lockedQuota(d.getLockedQuota())
                        .usedQuota(d.getUsedQuota())
                        .build())
                .collect(Collectors.toList());
    }
}
