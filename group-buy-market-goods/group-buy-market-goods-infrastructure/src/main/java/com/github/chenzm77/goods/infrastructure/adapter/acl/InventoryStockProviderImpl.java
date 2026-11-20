package com.github.chenzm77.goods.infrastructure.adapter.acl;

import com.github.chenzm77.goods.domain.acl.InventoryStockProvider;
import com.github.chenzm77.goods.domain.product.model.vo.SaleableInventoryVO;
import com.github.chenzm77.inventory.api.v1_0_0.IInventoryService;
import com.github.chenzm77.inventory.api.v1_0_0.dto.SaleableInventoryDTO;
import io.opentelemetry.context.Context;
import org.apache.dubbo.config.annotation.DubboReference;
import org.apache.dubbo.rpc.RpcContext;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

@Component
public class InventoryStockProviderImpl implements InventoryStockProvider {

    @DubboReference(version = IInventoryService.VERSION, check = false)
    private IInventoryService inventoryService;

    @Override
    public CompletableFuture<List<SaleableInventoryVO>> batchQuerySaleableInventoryAsync(
            List<Long> skuIds, Long activityId) {
        Context requestContext = Context.current();
        CompletableFuture<List<SaleableInventoryDTO>> response = RpcContext.getServiceContext()
                .asyncCall(() -> inventoryService.batchQuerySaleableInventory(skuIds, activityId));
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
