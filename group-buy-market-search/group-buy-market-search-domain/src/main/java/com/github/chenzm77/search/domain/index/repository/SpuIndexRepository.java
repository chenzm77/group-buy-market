package com.github.chenzm77.search.domain.index.repository;

import com.github.chenzm77.search.domain.index.model.aggregate.SpuIndexDoc;

import java.util.List;

public interface SpuIndexRepository {

    void save(SpuIndexDoc doc);

    /** 只更新销量字段。文档不存在时返回 false，由调用方拉取完整快照。 */
    boolean updateSalesIfPresent(Long spuId, long sales, long version);

    void delete(Long spuId);

    SearchResult search(String keyword, String queryType, Integer page, long queryTime);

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
