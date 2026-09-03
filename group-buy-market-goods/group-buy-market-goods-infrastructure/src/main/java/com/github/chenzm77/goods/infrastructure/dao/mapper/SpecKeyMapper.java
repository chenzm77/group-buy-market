package com.github.chenzm77.goods.infrastructure.dao.mapper;

import com.github.chenzm77.goods.infrastructure.dao.po.SpecKeyPO;

import java.util.List;

public interface SpecKeyMapper {
    List<SpecKeyPO> selectBySpuId(Long spuId);
    void insert(SpecKeyPO po);
    void update(SpecKeyPO po);
    void deleteById(Long id);
    void deleteBySpuId(Long spuId);
}
