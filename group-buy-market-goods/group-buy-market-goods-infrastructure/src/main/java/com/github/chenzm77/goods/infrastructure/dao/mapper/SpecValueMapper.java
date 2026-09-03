package com.github.chenzm77.goods.infrastructure.dao.mapper;

import com.github.chenzm77.goods.infrastructure.dao.po.SpecValuePO;

import java.util.List;

public interface SpecValueMapper {
    List<SpecValuePO> selectBySpuId(Long spuId);
    List<SpecValuePO> selectBySpecKeyId(Long specKeyId);
    void insert(SpecValuePO po);
    void update(SpecValuePO po);
    void deleteById(Long id);
    void deleteBySpuId(Long spuId);
}
