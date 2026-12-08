package com.github.chenzm77.goods.infrastructure.dao.mapper;

import com.github.chenzm77.goods.infrastructure.dao.po.SpuPO;

public interface SpuMapper {
    SpuPO selectById(Long id);
    Long lockById(Long id);
    void insert(SpuPO po);
    void update(SpuPO po);
    void deleteById(Long id);
}
