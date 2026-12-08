package com.github.chenzm77.goods.domain.product.service.impl;

import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.model.entity.SpecKey;
import com.github.chenzm77.goods.domain.product.model.entity.SpecValue;
import com.github.chenzm77.goods.domain.product.model.valueobject.SkuSpec;
import com.github.chenzm77.goods.domain.product.repository.ProductRepository;
import com.github.chenzm77.goods.domain.product.service.ProductDomainService;
import com.github.chenzm77.goods.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class ProductDomainServiceImpl implements ProductDomainService {

    @Resource
    private ProductRepository productRepository;

    @Override
    public Spu requireSpu(Long spuId) {
        Spu spu = productRepository.findById(spuId);
        if (spu == null) {
            throw new AppException(
                    ResponseCode.SPU_NOT_FOUND.getCode(),
                    ResponseCode.SPU_NOT_FOUND.getInfo(),
                    ResponseCode.SPU_NOT_FOUND.getCategory());
        }
        return spu;
    }

    @Override
    public Long createSpu(Spu spu) {
        validateSpecDefinitions(spu.getSpecKeys());
        spu.create();
        productRepository.save(spu);
        return spu.getId();
    }

    @Override
    public void updateSpu(Spu spu) {
        if (spu == null || spu.getId() == null) {
            throw new IllegalArgumentException("更新 SPU 缺少 spuId");
        }
        Spu existing = requireSpu(spu.getId());
        spu.update();
        if (spu.getStatus() == 1) {
            if (spu.getMainImage() == null) {
                throw new AppException(
                        ResponseCode.PRODUCT_NOT_SALEABLE.getCode(),
                        "SPU 配置主图后才能发布",
                        ResponseCode.PRODUCT_NOT_SALEABLE.getCategory());
            }
            if (existing.getSkus() == null || existing.getSkus().stream().noneMatch(Sku::isEnabled)) {
                throw new AppException(
                        ResponseCode.PRODUCT_NOT_SALEABLE.getCode(),
                        "SPU 至少有一个启用 SKU 才能发布",
                        ResponseCode.PRODUCT_NOT_SALEABLE.getCategory());
            }
        }
        productRepository.update(spu);
    }

    @Override
    public void replaceSpuSpecs(Long spuId, List<SpecKey> specKeys) {
        Spu spu = requireSpu(spuId);
        if (spu.getSkus() != null && !spu.getSkus().isEmpty()) {
            throw new AppException(
                    ResponseCode.SKU_SPEC_INVALID.getCode(),
                    "SPU 已创建 SKU，不能再替换规格结构",
                    ResponseCode.SKU_SPEC_INVALID.getCategory());
        }
        validateSpecDefinitions(specKeys);
        productRepository.deleteSpecKeysBySpuId(spuId);
        productRepository.saveSpecKeys(spuId, specKeys);
    }

    @Override
    public void deleteSpu(Long spuId) {
        productRepository.delete(spuId);
    }

    @Override
    public Long createSku(Sku sku, List<Long> specValueIds) {
        validateSkuPriceAndStatus(sku, false);
        Spu spu = requireSpu(sku.getSpuId());
        List<SpecKey> specKeys = productRepository.querySpecKeysBySpuId(sku.getSpuId());
        configureSkuSpecs(sku, specValueIds, specKeys);
        assertSpecCombinationUnique(spu, sku);
        if (sku.getImage() == null || sku.getImage().isEmpty()) {
            sku.setImage(findDefaultImage(sku.getSpuId(), sku.getSpecs(), specKeys));
        }
        sku.create();
        productRepository.saveSku(sku);
        return sku.getId();
    }

    @Override
    public void updateSku(Sku sku) {
        if (sku == null || sku.getId() == null || sku.getSpuId() == null) {
            throw new IllegalArgumentException("更新 SKU 缺少 skuId/spuId");
        }
        Sku existing = productRepository.findSkuById(sku.getId());
        if (existing == null || !sku.getSpuId().equals(existing.getSpuId())) {
            throw new AppException(
                    ResponseCode.SKU_NOT_FOUND.getCode(),
                    ResponseCode.SKU_NOT_FOUND.getInfo(),
                    ResponseCode.SKU_NOT_FOUND.getCategory());
        }
        sku.setSpecs(existing.getSpecs());
        sku.setSpecSignature(existing.getSpecSignature());
        sku.setCreateTime(existing.getCreateTime());
        sku.setPrice(sku.getPrice() == null ? existing.getPrice() : sku.getPrice());
        sku.setImage(sku.getImage() == null ? existing.getImage() : sku.getImage());
        sku.setStatus(sku.getStatus() == null ? existing.getStatus() : sku.getStatus());
        validateSkuPriceAndStatus(sku, true);
        sku.touch();
        productRepository.updateSku(sku);
    }

    private void configureSkuSpecs(Sku sku, List<Long> specValueIds, List<SpecKey> specKeys) {
        List<Long> selectedValueIds = specValueIds == null ? Collections.emptyList() : specValueIds;
        if (specKeys == null || specKeys.isEmpty()) {
            if (!selectedValueIds.isEmpty()) {
                throw new AppException(
                        ResponseCode.SKU_SPEC_INVALID.getCode(),
                        "无规格 SPU 不能选择规格值",
                        ResponseCode.SKU_SPEC_INVALID.getCategory());
            }
            sku.setSpecs(Collections.emptyList());
            sku.setSpecSignature("DEFAULT");
            return;
        }

        Set<Long> selectedValueIdSet = new HashSet<>(selectedValueIds);
        if (selectedValueIdSet.size() != selectedValueIds.size()) {
            throw new AppException(
                    ResponseCode.SKU_SPEC_INVALID.getCode(),
                    "规格值不能重复选择",
                    ResponseCode.SKU_SPEC_INVALID.getCategory());
        }

        List<SkuSpec> specs = new ArrayList<>();
        Set<Long> matchedValueIds = new HashSet<>();
        for (SpecKey specKey : specKeys) {
            List<SpecValue> selectedValues = specKey.getValues() == null
                    ? Collections.emptyList()
                    : specKey.getValues().stream()
                            .filter(value -> selectedValueIdSet.contains(value.getId()))
                            .collect(Collectors.toList());
            if (selectedValues.size() != 1) {
                throw new AppException(
                        ResponseCode.SKU_SPEC_INVALID.getCode(),
                        "每个规格维度必须且只能选择一个值: " + specKey.getSpecName(),
                        ResponseCode.SKU_SPEC_INVALID.getCategory());
            }
            SpecValue selectedValue = selectedValues.get(0);
            matchedValueIds.add(selectedValue.getId());
            specs.add(SkuSpec.builder()
                    .specKeyId(specKey.getId())
                    .specName(specKey.getSpecName())
                    .specValueId(selectedValue.getId())
                    .specValue(selectedValue.getSpecValue())
                    .build());
        }
        if (!matchedValueIds.equals(selectedValueIdSet)) {
            throw new AppException(
                    ResponseCode.SKU_SPEC_INVALID.getCode(),
                    "存在不属于当前 SPU 的规格值",
                    ResponseCode.SKU_SPEC_INVALID.getCategory());
        }
        specs.sort(Comparator.comparing(SkuSpec::getSpecKeyId));
        sku.setSpecs(specs);
        sku.setSpecSignature(specs.stream()
                .map(spec -> spec.getSpecKeyId() + ":" + spec.getSpecValueId())
                .collect(Collectors.joining("|")));
    }

    private void assertSpecCombinationUnique(Spu spu, Sku sku) {
        if (spu.getSkus() == null) {
            return;
        }
        for (Sku existingSku : spu.getSkus()) {
            if (sku.getSpecSignature().equals(existingSku.getSpecSignature())) {
                throw new AppException(
                        ResponseCode.SKU_SPEC_DUPLICATED.getCode(),
                        ResponseCode.SKU_SPEC_DUPLICATED.getInfo(),
                        ResponseCode.SKU_SPEC_DUPLICATED.getCategory());
            }
        }
    }

    private String findDefaultImage(Long spuId, List<SkuSpec> specs, List<SpecKey> specKeys) {
        if (specs == null || specs.isEmpty() || specKeys == null || specKeys.isEmpty()) {
            return resolveSpuMainImage(spuId);
        }
        Set<Long> selectedValueIds = specs.stream().map(SkuSpec::getSpecValueId).collect(Collectors.toSet());
        for (SpecKey specKey : specKeys) {
            if (Boolean.TRUE.equals(specKey.getImageEnabled()) && specKey.getValues() != null) {
                for (SpecValue value : specKey.getValues()) {
                    if (selectedValueIds.contains(value.getId())
                            && value.getImage() != null && !value.getImage().isEmpty()) {
                        return value.getImage();
                    }
                }
            }
        }
        return resolveSpuMainImage(spuId);
    }

    private void validateSpecDefinitions(List<SpecKey> specKeys) {
        if (specKeys == null || specKeys.isEmpty()) {
            return;
        }
        Set<String> keyNames = new HashSet<>();
        int imageKeyCount = 0;
        for (SpecKey specKey : specKeys) {
            String keyName = normalizeName(specKey.getSpecName());
            if (keyName == null || !keyNames.add(keyName)) {
                throw new AppException(
                        ResponseCode.SKU_SPEC_INVALID.getCode(),
                        "规格维度名称不能为空或重复",
                        ResponseCode.SKU_SPEC_INVALID.getCategory());
            }
            specKey.setSpecName(specKey.getSpecName().trim());
            specKey.setImageEnabled(Boolean.TRUE.equals(specKey.getImageEnabled()));
            specKey.setSortOrder(specKey.getSortOrder() == null ? 0 : specKey.getSortOrder());
            if (Boolean.TRUE.equals(specKey.getImageEnabled())) {
                imageKeyCount++;
            }
            if (specKey.getValues() == null || specKey.getValues().isEmpty()) {
                throw new AppException(
                        ResponseCode.SKU_SPEC_INVALID.getCode(),
                        "规格维度必须包含至少一个规格值: " + specKey.getSpecName(),
                        ResponseCode.SKU_SPEC_INVALID.getCategory());
            }
            Set<String> valueNames = new HashSet<>();
            for (SpecValue specValue : specKey.getValues()) {
                String valueName = normalizeName(specValue.getSpecValue());
                if (valueName == null || !valueNames.add(valueName)) {
                    throw new AppException(
                            ResponseCode.SKU_SPEC_INVALID.getCode(),
                            "规格值不能为空或重复: " + specKey.getSpecName(),
                            ResponseCode.SKU_SPEC_INVALID.getCategory());
                }
                specValue.setSpecValue(specValue.getSpecValue().trim());
                specValue.setSortOrder(specValue.getSortOrder() == null ? 0 : specValue.getSortOrder());
            }
        }
        if (imageKeyCount > 1) {
            throw new AppException(
                    ResponseCode.SKU_SPEC_INVALID.getCode(),
                    "一个 SPU 最多只能有一个图片规格维度",
                    ResponseCode.SKU_SPEC_INVALID.getCategory());
        }
    }

    private String normalizeName(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        return value.trim().toLowerCase(java.util.Locale.ROOT);
    }

    private void validateSkuPriceAndStatus(Sku sku, boolean statusRequired) {
        if (sku == null || sku.getSpuId() == null) {
            throw new IllegalArgumentException("SKU 缺少 spuId");
        }
        if (sku.getPrice() == null || sku.getPrice() <= 0) {
            throw new AppException(
                    ResponseCode.PRICE_INVALID.getCode(),
                    ResponseCode.PRICE_INVALID.getInfo(),
                    ResponseCode.PRICE_INVALID.getCategory());
        }
        Integer status = sku.getStatus();
        if ((statusRequired && status == null) || (status != null && status != 0 && status != 1)) {
            throw new IllegalArgumentException("SKU 状态只能是 0、1");
        }
    }

    private String resolveSpuMainImage(Long spuId) {
        Spu spu = productRepository.findById(spuId);
        return spu != null ? spu.getMainImage() : null;
    }

    @Override
    public Long deleteSku(Long skuId) {
        Sku sku = productRepository.findSkuById(skuId);
        if (sku == null) {
            return null;
        }
        productRepository.deleteSku(skuId);
        return sku.getSpuId();
    }
}
