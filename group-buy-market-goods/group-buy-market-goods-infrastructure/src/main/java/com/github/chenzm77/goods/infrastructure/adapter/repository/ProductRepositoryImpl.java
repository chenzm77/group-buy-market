package com.github.chenzm77.goods.infrastructure.adapter.repository;

import com.alibaba.fastjson.JSON;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.model.entity.SpecKey;
import com.github.chenzm77.goods.domain.product.model.entity.SpecValue;
import com.github.chenzm77.goods.domain.product.repository.ProductRepository;
import com.github.chenzm77.goods.infrastructure.dao.SkuMapper;
import com.github.chenzm77.goods.infrastructure.dao.SpecKeyMapper;
import com.github.chenzm77.goods.infrastructure.dao.SpecValueMapper;
import com.github.chenzm77.goods.infrastructure.dao.SpuMapper;
import com.github.chenzm77.goods.infrastructure.dao.po.SkuPO;
import com.github.chenzm77.goods.infrastructure.dao.po.SpecKeyPO;
import com.github.chenzm77.goods.infrastructure.dao.po.SpecValuePO;
import com.github.chenzm77.goods.infrastructure.dao.po.SpuPO;
import org.springframework.stereotype.Repository;

import javax.annotation.Resource;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Repository
public class ProductRepositoryImpl implements ProductRepository {

    @Resource
    private SpuMapper spuMapper;

    @Resource
    private SkuMapper skuMapper;

    @Resource
    private SpecKeyMapper specKeyMapper;

    @Resource
    private SpecValueMapper specValueMapper;

    @Override
    public Spu findById(Long spuId) {
        SpuPO spuPO = spuMapper.selectById(spuId);
        if (spuPO == null) {
            return null;
        }
        List<SkuPO> skuPOS = skuMapper.selectBySpuId(spuId);
        List<SpecKey> specKeys = querySpecKeysBySpuId(spuId);
        return toEntity(spuPO, skuPOS, specKeys);
    }

    @Override
    public void save(Spu spu) {
        spuMapper.insert(toPO(spu));
        if (spu.getSkus() != null) {
            spu.getSkus().forEach(sku -> skuMapper.insert(toPO(sku)));
        }
        if (spu.getSpecKeys() != null) {
            spu.getSpecKeys().forEach(specKey -> {
                specKeyMapper.insert(toPO(specKey));
                if (specKey.getValues() != null) {
                    specKey.getValues().forEach(specValue -> specValueMapper.insert(toPO(specValue)));
                }
            });
        }
    }

    @Override
    public void update(Spu spu) {
        spuMapper.update(toPO(spu));
    }

    @Override
    public void delete(Long spuId) {
        spuMapper.deleteById(spuId);
    }

    @Override
    public void saveSku(Sku sku) {
        skuMapper.insert(toPO(sku));
    }

    @Override
    public void updateSku(Sku sku) {
        skuMapper.update(toPO(sku));
    }

    @Override
    public void deleteSku(Long skuId) {
        skuMapper.deleteById(skuId);
    }

    private Spu toEntity(SpuPO po, List<SkuPO> skuPOS) {
        return Spu.builder()
                .id(po.getId())
                .name(po.getName())
                .description(po.getDescription())
                .mainImage(po.getMainImage())
                .images(parseList(po.getImages()))
                .tags(parseList(po.getTags()))
                .sales(po.getSales())
                .status(po.getStatus())
                .createTime(po.getCreateTime())
                .updateTime(po.getUpdateTime())
                .skus(skuPOS == null ? Collections.emptyList() : skuPOS.stream().map(this::toEntity).collect(Collectors.toList()))
                .build();
    }

    private Spu toEntity(SpuPO po, List<SkuPO> skuPOS, List<SpecKey> specKeys) {
        return Spu.builder()
                .id(po.getId())
                .name(po.getName())
                .description(po.getDescription())
                .mainImage(po.getMainImage())
                .images(parseList(po.getImages()))
                .tags(parseList(po.getTags()))
                .sales(po.getSales())
                .status(po.getStatus())
                .createTime(po.getCreateTime())
                .updateTime(po.getUpdateTime())
                .skus(skuPOS == null ? Collections.emptyList() : skuPOS.stream().map(this::toEntity).collect(Collectors.toList()))
                .specKeys(specKeys == null ? Collections.emptyList() : specKeys)
                .build();
    }

    private Sku toEntity(SkuPO po) {
        return Sku.builder()
                .id(po.getId())
                .spuId(po.getSpuId())
                .specJson(po.getSpecJson())
                .price(po.getPrice())
                .image(po.getImage())
                .status(po.getStatus())
                .build();
    }

    private SpuPO toPO(Spu spu) {
        SpuPO po = new SpuPO();
        po.setId(spu.getId());
        po.setName(spu.getName());
        po.setDescription(spu.getDescription());
        po.setMainImage(spu.getMainImage());
        po.setImages(JSON.toJSONString(spu.getImages()));
        po.setTags(JSON.toJSONString(spu.getTags()));
        po.setSales(spu.getSales());
        po.setStatus(spu.getStatus());
        po.setCreateTime(spu.getCreateTime());
        po.setUpdateTime(spu.getUpdateTime());
        return po;
    }

    private SkuPO toPO(Sku sku) {
        SkuPO po = new SkuPO();
        po.setId(sku.getId());
        po.setSpuId(sku.getSpuId());
        po.setSpecJson(sku.getSpecJson());
        po.setPrice(sku.getPrice());
        po.setImage(sku.getImage());
        po.setStatus(sku.getStatus());
        return po;
    }

    @Override
    public List<SpecKey> querySpecKeysBySpuId(Long spuId) {
        List<SpecKeyPO> keyPOS = specKeyMapper.selectBySpuId(spuId);
        if (keyPOS == null || keyPOS.isEmpty()) {
            return Collections.emptyList();
        }
        List<SpecValuePO> valuePOS = specValueMapper.selectBySpuId(spuId);
        return keyPOS.stream()
                .map(keyPO -> toEntity(keyPO, valuePOS))
                .collect(Collectors.toList());
    }

    @Override
    public void saveSpecKeys(List<SpecKey> specKeys) {
        if (specKeys != null) {
            specKeys.forEach(specKey -> {
                specKeyMapper.insert(toPO(specKey));
                if (specKey.getValues() != null) {
                    specKey.getValues().forEach(specValue -> specValueMapper.insert(toPO(specValue)));
                }
            });
        }
    }

    @Override
    public void deleteSpecKeysBySpuId(Long spuId) {
        specValueMapper.deleteBySpuId(spuId);
        specKeyMapper.deleteBySpuId(spuId);
    }

    private SpecKey toEntity(SpecKeyPO keyPO, List<SpecValuePO> allValuePOS) {
        List<SpecValue> values = Collections.emptyList();
        if (allValuePOS != null) {
            values = allValuePOS.stream()
                    .filter(v -> v.getSpecKeyId().equals(keyPO.getId()))
                    .map(this::toEntity)
                    .collect(Collectors.toList());
        }
        return SpecKey.builder()
                .id(keyPO.getId())
                .spuId(keyPO.getSpuId())
                .specName(keyPO.getSpecName())
                .imageEnabled(keyPO.getImageEnabled() != null && keyPO.getImageEnabled() == 1)
                .sortOrder(keyPO.getSortOrder())
                .values(values)
                .build();
    }

    private SpecValue toEntity(SpecValuePO po) {
        return SpecValue.builder()
                .id(po.getId())
                .spuId(po.getSpuId())
                .specKeyId(po.getSpecKeyId())
                .specValue(po.getSpecValue())
                .image(po.getImage())
                .sortOrder(po.getSortOrder())
                .build();
    }

    private SpecKeyPO toPO(SpecKey specKey) {
        SpecKeyPO po = new SpecKeyPO();
        po.setId(specKey.getId());
        po.setSpuId(specKey.getSpuId());
        po.setSpecName(specKey.getSpecName());
        po.setImageEnabled(specKey.getImageEnabled() != null && specKey.getImageEnabled() ? 1 : 0);
        po.setSortOrder(specKey.getSortOrder());
        long now = Instant.now().getEpochSecond();
        po.setCreateTime(now);
        po.setUpdateTime(now);
        return po;
    }

    private SpecValuePO toPO(SpecValue specValue) {
        SpecValuePO po = new SpecValuePO();
        po.setId(specValue.getId());
        po.setSpuId(specValue.getSpuId());
        po.setSpecKeyId(specValue.getSpecKeyId());
        po.setSpecValue(specValue.getSpecValue());
        po.setImage(specValue.getImage());
        po.setSortOrder(specValue.getSortOrder());
        long now = Instant.now().getEpochSecond();
        po.setCreateTime(now);
        po.setUpdateTime(now);
        return po;
    }

    private List<String> parseList(String json) {
        if (json == null || json.trim().isEmpty()) {
            return Collections.emptyList();
        }
        return JSON.parseArray(json, String.class);
    }
}
