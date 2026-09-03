package com.github.chenzm77.goods.domain.product.model.aggregate;

import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.model.entity.SpecKey;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Spu implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    private String name;
    private String mainImage;
    private List<String> carouselImages;
    private List<String> detailImages;
    private List<String> tags;
    private Integer status;
    private Long createTime;
    private Long updateTime;
    private List<Sku> skus;
    private List<SpecKey> specKeys;

    public void create() {
        normalizeContent();
        long now = Instant.now().getEpochSecond();
        this.createTime = now;
        this.updateTime = now;
        this.status = 0;
    }

    public void update() {
        normalizeContent();
        validateStatus();
        this.updateTime = Instant.now().getEpochSecond();
    }

    public void touch() {
        this.updateTime = Instant.now().getEpochSecond();
    }

    public void publish() {
        this.status = 1;
        touch();
    }

    public void unpublish() {
        this.status = 2;
        touch();
    }

    public boolean isSearchable() {
        return status != null && status == 1;
    }

    private void normalizeContent() {
        if (name == null || name.trim().isEmpty() || name.trim().length() > 255) {
            throw new IllegalArgumentException("SPU 商品标题不能为空且不能超过 255 个字符");
        }
        this.name = name.trim();
        this.mainImage = trimToNull(mainImage);
        this.carouselImages = normalizeList(carouselImages, false);
        this.detailImages = normalizeList(detailImages, false);
        this.tags = normalizeList(tags, true);
    }

    private void validateStatus() {
        if (status == null || (status != 0 && status != 1 && status != 2)) {
            throw new IllegalArgumentException("SPU 状态只能是 0、1、2");
        }
    }

    private List<String> normalizeList(List<String> values, boolean ignoreCase) {
        List<String> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (values == null) {
            return result;
        }
        for (String value : values) {
            String normalized = trimToNull(value);
            if (normalized == null) {
                continue;
            }
            String key = ignoreCase ? normalized.toLowerCase(Locale.ROOT) : normalized;
            if (seen.add(key)) {
                result.add(normalized);
            }
        }
        return result;
    }

    private String trimToNull(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        return value.trim();
    }
}