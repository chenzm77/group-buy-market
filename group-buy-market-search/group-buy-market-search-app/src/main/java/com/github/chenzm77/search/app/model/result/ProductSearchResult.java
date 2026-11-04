package com.github.chenzm77.search.app.model.result;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 商品检索用例的分页结果，由 RPC 层转换为调用方的数据契约。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductSearchResult {

    private List<ProductSearchItem> items;
    private Integer total;
    private Integer totalPages;
    private Integer currentPage;
}

