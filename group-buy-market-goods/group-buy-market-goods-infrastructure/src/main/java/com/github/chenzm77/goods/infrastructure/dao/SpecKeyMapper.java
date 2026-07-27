package com.github.chenzm77.goods.infrastructure.dao;

import com.github.chenzm77.goods.infrastructure.dao.po.SpecKeyPO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface SpecKeyMapper {
    List<SpecKeyPO> selectBySpuId(Long spuId);
    void insert(SpecKeyPO po);
    void update(SpecKeyPO po);
    void deleteById(Long id);
    void deleteBySpuId(Long spuId);
}
