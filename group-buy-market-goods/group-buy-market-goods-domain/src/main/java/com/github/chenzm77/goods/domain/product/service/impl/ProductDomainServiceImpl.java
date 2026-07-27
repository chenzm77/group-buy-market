package com.github.chenzm77.goods.domain.product.service.impl;

import com.github.chenzm77.goods.domain.activity.model.aggregate.Activity;
import com.github.chenzm77.goods.domain.activity.model.entity.ActivityItem;
import com.github.chenzm77.goods.domain.activity.repository.ActivityRepository;
import com.github.chenzm77.goods.domain.index.model.aggregate.SpuIndexDoc;
import com.github.chenzm77.goods.domain.index.repository.SpuIndexRepository;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.model.entity.SpecKey;
import com.github.chenzm77.goods.domain.product.model.entity.SpecValue;
import com.github.chenzm77.goods.domain.product.repository.ProductRepository;
import com.github.chenzm77.goods.domain.product.service.ProductDomainService;
import com.github.chenzm77.goods.types.enums.ResponseCode;
import com.github.chenzm77.goods.types.exception.AppException;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class ProductDomainServiceImpl implements ProductDomainService {

    @Resource
    private ProductRepository productRepository;

    @Resource
    private ActivityRepository activityRepository;

    @Resource
    private SpuIndexRepository spuIndexRepository;

    @Override
    public Spu getProductDetail(Long spuId) {
        Spu spu = productRepository.findById(spuId);
        if (spu == null) {
            throw new AppException(ResponseCode.SPU_NOT_FOUND.getCode(), ResponseCode.SPU_NOT_FOUND.getInfo());
        }
        return spu;
    }

    @Override
    public void createSpu(Spu spu) {
        spu.create();
        productRepository.save(spu);
    }

    @Override
    public void updateSpu(Spu spu) {
        spu.touch();
        productRepository.update(spu);
    }

    @Override
    public void deleteSpu(Long spuId) {
        productRepository.delete(spuId);
        spuIndexRepository.delete(spuId);
    }

    @Override
    public void createSku(Sku sku) {
        List<SpecKey> specKeys = productRepository.querySpecKeysBySpuId(sku.getSpuId());
        validateSkuSpec(sku.getSpuId(), sku, specKeys);
        if (sku.getImage() == null || sku.getImage().isEmpty()) {
            sku.setImage(findDefaultImage(sku.getSpuId(), sku.getSpecJson(), specKeys));
        }
        productRepository.saveSku(sku);
    }

    @Override
    public void updateSku(Sku sku) {
        List<SpecKey> specKeys = productRepository.querySpecKeysBySpuId(sku.getSpuId());
        validateSkuSpec(sku.getSpuId(), sku, specKeys);
        if (sku.getImage() == null || sku.getImage().isEmpty()) {
            sku.setImage(findDefaultImage(sku.getSpuId(), sku.getSpecJson(), specKeys));
        }
        productRepository.updateSku(sku);
    }

    @Override
    public void validateSkuSpec(Long spuId, Sku sku, List<SpecKey> specKeys) {
        if (specKeys == null || specKeys.isEmpty()) {
            return;
        }

        String specJson = sku.getSpecJson();
        if (specJson == null || specJson.trim().isEmpty()) {
            throw new AppException(ResponseCode.SKU_SPEC_INVALID.getCode(), ResponseCode.SKU_SPEC_INVALID.getInfo());
        }

        JSONArray specArray;
        try {
            specArray = JSON.parseArray(specJson);
        } catch (Exception e) {
            throw new AppException(ResponseCode.SKU_SPEC_INVALID.getCode(), "specJson格式非法");
        }

        if (specArray == null || specArray.isEmpty()) {
            throw new AppException(ResponseCode.SKU_SPEC_INVALID.getCode(), "specJson不能为空");
        }

        // 1. 校验每个keyId/valueId有效性
        Set<Long> keyIdSet = specKeys.stream().map(SpecKey::getId).collect(Collectors.toSet());
        for (int i = 0; i < specArray.size(); i++) {
            JSONObject specObj = specArray.getJSONObject(i);
            Long keyId = specObj.getLong("keyId");
            Long valueId = specObj.getLong("valueId");

            if (keyId == null || !keyIdSet.contains(keyId)) {
                throw new AppException(ResponseCode.SKU_SPEC_INVALID.getCode(),
                        "specJson中keyId=" + keyId + "不属于当前SPU");
            }

            SpecKey specKey = specKeys.stream().filter(k -> k.getId().equals(keyId)).findFirst().orElse(null);
            if (specKey == null || specKey.getValues() == null) {
                throw new AppException(ResponseCode.SKU_SPEC_INVALID.getCode(),
                        "specJson中keyId=" + keyId + "对应的规格不存在");
            }

            boolean valueValid = specKey.getValues().stream().anyMatch(v -> v.getId().equals(valueId));
            if (!valueValid) {
                throw new AppException(ResponseCode.SKU_SPEC_INVALID.getCode(),
                        "specJson中valueId=" + valueId + "不属于对应的规格维度keyId=" + keyId);
            }
        }

        // 2. 校验是否覆盖所有SpecKey
        Set<Long> coveredKeyIds = specArray.stream()
                .map(obj -> ((JSONObject) obj).getLong("keyId"))
                .collect(Collectors.toSet());
        for (SpecKey specKey : specKeys) {
            if (!coveredKeyIds.contains(specKey.getId())) {
                throw new AppException(ResponseCode.SKU_SPEC_INVALID.getCode(),
                        "SKU规格组合缺少规格维度: " + specKey.getSpecName());
            }
        }

        // 3. 校验同一个SPU下规格组合不重复
        Spu spu = productRepository.findById(spuId);
        if (spu != null && spu.getSkus() != null) {
            for (Sku existingSku : spu.getSkus()) {
                if (existingSku.getId() != null && existingSku.getId().equals(sku.getId())) {
                    continue;
                }
                if (isSameSpecCombination(specJson, existingSku.getSpecJson())) {
                    throw new AppException(ResponseCode.SKU_SPEC_DUPLICATED.getCode(), ResponseCode.SKU_SPEC_DUPLICATED.getInfo());
                }
            }
        }
    }

    private boolean isSameSpecCombination(String specJson1, String specJson2) {
        if (specJson1 == null || specJson2 == null) {
            return false;
        }
        try {
            JSONArray arr1 = JSON.parseArray(specJson1);
            JSONArray arr2 = JSON.parseArray(specJson2);
            if (arr1.size() != arr2.size()) {
                return false;
            }
            Set<String> set1 = new HashSet<>();
            for (int i = 0; i < arr1.size(); i++) {
                JSONObject obj = arr1.getJSONObject(i);
                set1.add(obj.getLong("keyId") + ":" + obj.getLong("valueId"));
            }
            for (int i = 0; i < arr2.size(); i++) {
                JSONObject obj = arr2.getJSONObject(i);
                if (!set1.contains(obj.getLong("keyId") + ":" + obj.getLong("valueId"))) {
                    return false;
                }
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private String findDefaultImage(Long spuId, String specJson, List<SpecKey> specKeys) {
        if (specJson == null || specJson.isEmpty() || specKeys == null || specKeys.isEmpty()) {
            return resolveSpuMainImage(spuId);
        }
        try {
            JSONArray specArray = JSON.parseArray(specJson);
            for (int i = 0; i < specArray.size(); i++) {
                JSONObject specObj = specArray.getJSONObject(i);
                Long valueId = specObj.getLong("valueId");
                for (SpecKey specKey : specKeys) {
                    if (specKey.getValues() != null) {
                        for (SpecValue value : specKey.getValues()) {
                            if (value.getId().equals(valueId) && value.getImage() != null && !value.getImage().isEmpty()) {
                                return value.getImage();
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            // ignore
        }
        return resolveSpuMainImage(spuId);
    }

    private String resolveSpuMainImage(Long spuId) {
        Spu spu = productRepository.findById(spuId);
        return spu != null ? spu.getMainImage() : null;
    }

    @Override
    public void deleteSku(Long skuId) {
        productRepository.deleteSku(skuId);
    }

    @Override
    public void rebuildProductIndex(Long spuId) {
        Spu spu = productRepository.findById(spuId);
        if (spu == null || !spu.isSearchable()) {
            spuIndexRepository.delete(spuId);
            return;
        }
        Activity activity = activityRepository.findCurrentBySpuId(spuId);
        Long minPrice = calculateMinPrice(spu.getSkus());
        Long activityMinPrice = calculateActivityMinPrice(activity);
        SpuIndexDoc doc = SpuIndexDoc.builder()
                .spuId(spu.getId())
                .spuName(spu.getName())
                .tags(spu.getTags())
                .mainImage(spu.getMainImage())
                .minPrice(minPrice)
                .activityMinPrice(activityMinPrice)
                .sortPrice(calculateSortPrice(minPrice, activityMinPrice))
                .sales(spu.getSales())
                .activityStatus(activity != null && activity.isEffectiveNow() ? 1 : 0)
                .createTime(spu.getCreateTime())
                .build();
        spuIndexRepository.save(doc);
    }

    private Long calculateMinPrice(List<Sku> skus) {
        if (skus == null || skus.isEmpty()) {
            return null;
        }
        return skus.stream()
                .filter(Sku::isEnabled)
                .map(Sku::getPrice)
                .min(Comparator.naturalOrder())
                .orElse(null);
    }

    private Long calculateActivityMinPrice(Activity activity) {
        if (activity == null || !activity.isEffectiveNow() || activity.getItems() == null || activity.getItems().isEmpty()) {
            return null;
        }
        return activity.getItems().stream()
                .map(ActivityItem::getSeckillPrice)
                .min(Comparator.naturalOrder())
                .orElse(null);
    }

    private Long calculateSortPrice(Long minPrice, Long activityMinPrice) {
        if (minPrice == null) {
            return activityMinPrice;
        }
        if (activityMinPrice == null) {
            return minPrice;
        }
        return Math.min(minPrice, activityMinPrice);
    }
}