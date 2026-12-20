package com.github.chenzm77.search.domain.index.repository;

import java.util.concurrent.CompletableFuture;
import com.github.chenzm77.search.domain.index.model.aggregate.SpuIndexDoc;

import java.util.List;

public interface SpuIndexRepository {

    /** 首次建档使用完整快照，文档已存在时仅合并商品字段。 */
    void upsertProduct(SpuIndexDoc doc);

    /** 仅在仍缺档时插入完整快照，已有文档只按版本更新销量。 */
    void upsertSales(SpuIndexDoc initial);

    /** 只更新销量字段。文档不存在时返回 false，由调用方拉取完整快照。 */
    boolean updateSalesIfPresent(Long spuId, long sales, long version);

    void delete(Long spuId);

    CompletableFuture<SearchResult> searchAsync(String keyword, String queryType, Integer page, long queryTime);

    class SearchResult {
        private List<SpuIndexDoc> items;
        private Integer total;
        private Integer totalPages;
        private Integer currentPage;

        public SearchResult(List<SpuIndexDoc> items, Integer total, Integer totalPages, Integer currentPage) {
            this.items = items;
            this.total = total;
            this.totalPages = totalPages;
            this.currentPage = currentPage;
        }

        public List<SpuIndexDoc> getItems() { return items; }
        public Integer getTotal() { return total; }
        public Integer getTotalPages() { return totalPages; }
        public Integer getCurrentPage() { return currentPage; }
    }
}
