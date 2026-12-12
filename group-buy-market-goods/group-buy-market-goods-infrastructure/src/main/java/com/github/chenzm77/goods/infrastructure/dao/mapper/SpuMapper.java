package com.github.chenzm77.goods.infrastructure.dao.mapper;

import com.github.chenzm77.goods.app.port.ProductPublication;
import com.github.chenzm77.goods.infrastructure.dao.po.SpuPO;

public interface SpuMapper extends ProductPublication {
    SpuPO selectById(Long id);
    void insert(SpuPO po);
    void update(SpuPO po);
    void deleteById(Long id);
}
