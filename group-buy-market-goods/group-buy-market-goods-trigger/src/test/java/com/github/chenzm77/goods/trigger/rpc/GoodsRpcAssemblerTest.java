package com.github.chenzm77.goods.trigger.rpc;

import com.github.chenzm77.goods.api.dto.CreateSpuCommandDTO;
import com.github.chenzm77.goods.api.dto.SpecKeyDefinitionDTO;
import com.github.chenzm77.goods.api.dto.SpecValueDefinitionDTO;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.model.vo.ProductIndexSnapshot;
import com.github.chenzm77.goods.domain.service.GoodsDomainService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GoodsRpcAssemblerTest {
    @Test
    void createDefinitionsRemainFreeOfPersistentIds() {
        var request = CreateSpuCommandDTO.builder().spuName("短袖").specKeys(List.of(
                SpecKeyDefinitionDTO.builder().specName("颜色").values(List.of(
                        SpecValueDefinitionDTO.builder().specValue("红色").build())).build())).build();

        var spu = GoodsRpcAssembler.toCreateSpu(request);

        assertEquals("短袖", spu.getName());
        assertNull(spu.getId());
        assertNull(spu.getSpecKeys().get(0).getId());
        assertNull(spu.getSpecKeys().get(0).getValues().get(0).getId());
        assertEquals("红色", spu.getSpecKeys().get(0).getValues().get(0).getSpecValue());
        assertTrue(GoodsRpcAssembler.toSpecKeys(null).isEmpty());
    }

    @Test
    void detailKeepsEmptyCollectionsAndTheExistingAvailabilityFlags() {
        var spu = Spu.builder().id(100L).name("短袖")
                .skus(List.of(Sku.builder().id(200L).price(100L).build())).build();
        var result = new GoodsDomainService.ProductDetailResult(
                spu, null, null, Map.of(), false, 5L, null, false);

        var dto = GoodsRpcAssembler.toDetailDTO(result);

        assertEquals(100L, dto.getSpuId());
        assertEquals(5L, dto.getSales());
        assertTrue(dto.getAvailableCoupons().isEmpty());
        assertTrue(dto.getTopWaitingTeams().isEmpty());
        assertTrue(dto.getSpecKeys().isEmpty());
        assertFalse(dto.getInventoryAvailable());
        assertFalse(dto.getGroupbuyStatsAvailable());
        assertFalse(dto.getCouponInfoAvailable());
        assertNull(dto.getSkus().get(0).getAvailableStock());
        assertEquals("SOLD_OUT", dto.getSkus().get(0).getStockStatus());
    }

    @Test
    void indexSnapshotKeepsTheNullableSubsectionsAndEmptySkuPrices() {
        var dto = GoodsRpcAssembler.toIndexSnapshotDTO(ProductIndexSnapshot.builder()
                .spuId(100L).name("短袖").build());
        assertEquals(100L, dto.getSpuId());
        assertEquals("短袖", dto.getName());
        assertTrue(dto.getSkuPrices().isEmpty());
        assertNull(dto.getActivity());
        assertNull(dto.getSales());
    }
}
