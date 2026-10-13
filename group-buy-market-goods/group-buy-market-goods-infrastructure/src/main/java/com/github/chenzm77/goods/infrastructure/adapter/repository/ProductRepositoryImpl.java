package com.github.chenzm77.goods.infrastructure.adapter.repository;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.model.entity.SpecKey;
import com.github.chenzm77.goods.domain.product.model.entity.SpecValue;
import com.github.chenzm77.goods.domain.product.model.valueobject.SkuSpec;
import com.github.chenzm77.goods.domain.product.repository.ProductRepository;
import com.github.chenzm77.goods.infrastructure.dao.mapper.SkuMapper;
import com.github.chenzm77.goods.infrastructure.dao.mapper.SpecKeyMapper;
import com.github.chenzm77.goods.infrastructure.dao.mapper.SpecValueMapper;
import com.github.chenzm77.goods.infrastructure.dao.mapper.SpuMapper;
import com.github.chenzm77.goods.infrastructure.dao.po.SkuPO;
import com.github.chenzm77.goods.infrastructure.dao.po.SpecKeyPO;
import com.github.chenzm77.goods.infrastructure.dao.po.SpecValuePO;
import com.github.chenzm77.goods.infrastructure.dao.po.SpuPO;
import com.github.chenzm77.goods.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.goods.infrastructure.util.segment.SegmentBizTag;
import com.github.chenzm77.goods.infrastructure.util.segment.SegmentIdGenerator;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;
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

    @Resource
    private SegmentIdGenerator segmentIdGenerator;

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
    public Sku findSkuById(Long skuId) {
        SkuPO po = skuMapper.selectById(skuId);
        return po == null ? null : toEntity(po);
    }

    @Override
    public void save(Spu spu) {
        if (spu.getId() == null) spu.setId(segmentIdGenerator.nextId(SegmentBizTag.SPU));
        SpuPO spuPO = toPO(spu);
        spuMapper.insert(spuPO);
        spu.setId(spuPO.getId());
        saveSpecKeys(spu.getId(), spu.getSpecKeys());
        if (spu.getSkus() != null) {
            spu.getSkus().forEach(sku -> {
                sku.setSpuId(spu.getId());
                saveSku(sku);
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
        if (sku.getId() == null) sku.setId(segmentIdGenerator.nextId(SegmentBizTag.SKU));
        SkuPO po = toPO(sku);
        try {
            skuMapper.insert(po);
        } catch (DuplicateKeyException duplicate) {
            throw new AppException(
                    ResponseCode.SKU_SPEC_DUPLICATED.getCode(),
                    ResponseCode.SKU_SPEC_DUPLICATED.getInfo(),
                    ResponseCode.SKU_SPEC_DUPLICATED.getCategory());
        }
        sku.setId(po.getId());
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
                .mainImage(po.getMainImage())
            .carouselImages(parseList(po.getCarouselImages()))
            .detailImages(parseList(po.getDetailImages()))
                .tags(parseList(po.getTags()))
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
                .mainImage(po.getMainImage())
            .carouselImages(parseList(po.getCarouselImages()))
            .detailImages(parseList(po.getDetailImages()))
                .tags(parseList(po.getTags()))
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
                .specs(parseSkuSpecs(po.getSpecJson()))
                .specSignature(po.getSpecSignature())
                .price(po.getPrice())
                .image(po.getImage())
                .status(po.getStatus())
                .createTime(po.getCreateTime())
                .updateTime(po.getUpdateTime())
                .build();
    }

    private SpuPO toPO(Spu spu) {
        SpuPO po = new SpuPO();
        po.setId(spu.getId());
        po.setName(spu.getName());
        po.setMainImage(spu.getMainImage());
        po.setCarouselImages(toJsonArray(spu.getCarouselImages()));
        po.setDetailImages(toJsonArray(spu.getDetailImages()));
        po.setTags(toJsonArray(spu.getTags()));
        po.setStatus(spu.getStatus());
        po.setCreateTime(spu.getCreateTime());
        po.setUpdateTime(spu.getUpdateTime());
        return po;
    }

    private SkuPO toPO(Sku sku) {
        SkuPO po = new SkuPO();
        po.setId(sku.getId());
        po.setSpuId(sku.getSpuId());
        po.setSpecJson(JSON.toJSONString(sku.getSpecs() == null ? Collections.emptyList() : sku.getSpecs()));
        po.setSpecSignature(sku.getSpecSignature());
        po.setPrice(sku.getPrice());
        po.setImage(sku.getImage());
        po.setStatus(sku.getStatus());
        po.setCreateTime(sku.getCreateTime());
        po.setUpdateTime(sku.getUpdateTime());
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
    public void saveSpecKeys(Long spuId, List<SpecKey> specKeys) {
        if (specKeys != null) {
            specKeys.forEach(specKey -> {
                if (specKey.getId() == null) specKey.setId(segmentIdGenerator.nextId(SegmentBizTag.SPEC_KEY));
                specKey.setSpuId(spuId);
                SpecKeyPO keyPO = toPO(specKey);
                specKeyMapper.insert(keyPO);
                specKey.setId(keyPO.getId());
                if (specKey.getValues() != null) {
                    specKey.getValues().forEach(specValue -> {
                        if (specValue.getId() == null) specValue.setId(segmentIdGenerator.nextId(SegmentBizTag.SPEC_VALUE));
                        specValue.setSpuId(spuId);
                        specValue.setSpecKeyId(specKey.getId());
                        SpecValuePO valuePO = toPO(specValue);
                        specValueMapper.insert(valuePO);
                        specValue.setId(valuePO.getId());
                    });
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

    private List<SkuSpec> parseSkuSpecs(String json) {
        if (json == null || json.trim().isEmpty()) {
            return Collections.emptyList();
        }
        JSONArray array = JSON.parseArray(json);
        return array.stream().map(value -> {
            JSONObject item = (JSONObject) value;
            return SkuSpec.builder()
                    .specKeyId(firstNonNull(item.getLong("specKeyId"), item.getLong("keyId")))
                    .specName(firstNonNull(item.getString("specName"), item.getString("keyName")))
                    .specValueId(firstNonNull(item.getLong("specValueId"), item.getLong("valueId")))
                    .specValue(firstNonNull(item.getString("specValue"), item.getString("valueName")))
                    .build();
        }).collect(Collectors.toList());
    }

    private <T> T firstNonNull(T preferred, T legacy) {
        return preferred != null ? preferred : legacy;
    }

    private String toJsonArray(List<String> values) {
        return JSON.toJSONString(values == null ? Collections.emptyList() : values);
    }
}
