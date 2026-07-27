package com.github.chenzm77.goods.infrastructure.dao;

import com.github.chenzm77.goods.infrastructure.dao.po.SpecValuePO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface SpecValueMapper {
    List<SpecValuePO> selectBySpuId(Long spuId);
    List<SpecValuePO> selectBySpecKeyId(Long specKeyId);
    void insert(SpecValuePO po);
    void update(SpecValuePO po);
    void deleteById(Long id);
    void deleteBySpuId(Long spuId);
}
