package com.github.chenzm77.goods.infrastructure.dao.mapper;

import com.github.chenzm77.goods.infrastructure.dao.po.SkuPO;

import java.util.List;

public interface SkuMapper {
    SkuPO selectById(Long skuId);
    List<SkuPO> selectBySpuId(Long spuId);
    void insert(SkuPO po);
    void update(SkuPO po);
    void deleteById(Long id);
}
