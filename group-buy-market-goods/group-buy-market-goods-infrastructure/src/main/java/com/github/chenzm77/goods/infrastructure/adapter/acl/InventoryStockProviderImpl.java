package com.github.chenzm77.goods.infrastructure.adapter.acl;

import com.github.chenzm77.goods.domain.product.acl.InventoryStockProvider;
import com.github.chenzm77.goods.domain.product.model.vo.SaleableInventoryVO;
import com.github.chenzm77.inventory.api.IInventoryService;
import com.github.chenzm77.inventory.api.dto.SaleableInventoryDTO;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Component
public class InventoryStockProviderImpl implements InventoryStockProvider {

    @DubboReference(version = "1.0.0", check = false)
    private IInventoryService inventoryService;

    @Override
    public List<SaleableInventoryVO> batchQuerySaleableInventory(List<Long> skuIds, Long activityId) {
        List<SaleableInventoryDTO> list = inventoryService.batchQuerySaleableInventory(skuIds, activityId);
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
