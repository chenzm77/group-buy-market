package com.github.chenzm77.search.app.model.query;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 商品检索用例的搜索和分页条件，不承担 RPC 参数契约。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductSearchQuery {

    private String keyword;
    private String queryType;
    private Integer page;
}

