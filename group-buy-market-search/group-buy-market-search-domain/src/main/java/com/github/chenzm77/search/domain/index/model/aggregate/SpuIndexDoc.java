package com.github.chenzm77.search.domain.index.model.aggregate;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SpuIndexDoc implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long spuId;
    private Long productVersion;
    private String spuName;
    private List<String> tags;
    private String mainImage;
    private Long minPrice;
    private List<PricePeriod> pricePeriods;
    /** SPU 累计销量及其投影版本。 */
    private Long projectionVersion;
    private Long sales;
    private Integer status;
    private Long createTime;
}
