package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.goods.api.IGoodsService;
import com.github.chenzm77.goods.api.dto.OrderProductDTO;
import com.github.chenzm77.goods.api.dto.OrderProductRequestDTO;
import com.github.chenzm77.order.app.acl.GoodsProvider;

import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public class GoodsProviderImpl implements GoodsProvider {

    private final Supplier<IGoodsService> selectedGoodsService;

    public GoodsProviderImpl(Supplier<IGoodsService> selectedGoodsService) {
        this.selectedGoodsService = selectedGoodsService;
    }

    @Override
    public OrderProduct queryOrderProduct(Long spuId, List<Long> skuIds, Long activityId) {
        OrderProductDTO result = selectedGoodsService.get().queryOrderProduct(OrderProductRequestDTO.builder()
                .spuId(spuId).skuIds(skuIds).activityId(activityId).build());
        var prices = result.getSkuPrices().stream().collect(Collectors.toMap(
                OrderProductDTO.SkuPrice::getSkuId, price -> new SkuPrice(price.getSkuPrice(), price.getActivityPrice(),
                        price.getSpuName(), price.getImage(), price.getSpecDescription())));
        return new OrderProduct(prices, result.getGroupSize());
    }
}
