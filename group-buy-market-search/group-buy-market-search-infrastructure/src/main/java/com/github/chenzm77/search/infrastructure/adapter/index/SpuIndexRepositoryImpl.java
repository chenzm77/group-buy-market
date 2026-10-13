package com.github.chenzm77.search.infrastructure.adapter.index;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.SortOrder;
import co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch.core.SearchRequest;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.search.Hit;
import com.github.chenzm77.search.domain.index.model.aggregate.SpuIndexDoc;
import com.github.chenzm77.search.domain.index.repository.SpuIndexRepository;
import com.github.chenzm77.search.types.common.Constants;
import com.github.chenzm77.search.types.enums.ProductQueryType;
import com.github.chenzm77.search.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import java.io.IOException;
import java.util.List;
import java.util.stream.Collectors;

@Component
public class SpuIndexRepositoryImpl implements SpuIndexRepository {

    @Resource
    private ElasticsearchClient elasticsearchClient;

    @Value("${search.page-size:20}")
    private int pageSize;

    @Override
    public void save(SpuIndexDoc doc) {
        try {
            elasticsearchClient.index(i -> i
                    .index(Constants.EsIndex.SPU_INDEX)
                    .id(String.valueOf(doc.getSpuId()))
                    .document(doc));
        } catch (IOException e) {
            throw new AppException(
                    ResponseCode.ES_INDEX_SAVE_ERROR.getCode(),
                    ResponseCode.ES_INDEX_SAVE_ERROR.getInfo(),
                    ResponseCode.ES_INDEX_SAVE_ERROR.getCategory());
        }
    }

    @Override
    public SpuIndexDoc findById(Long spuId) {
        try {
            co.elastic.clients.elasticsearch.core.GetResponse<SpuIndexDoc> resp = elasticsearchClient.get(
                    g -> g.index(Constants.EsIndex.SPU_INDEX).id(String.valueOf(spuId)), SpuIndexDoc.class);
            return resp.found() ? resp.source() : null;
        } catch (IOException e) {
            throw new AppException(
                    ResponseCode.ES_INDEX_QUERY_ERROR.getCode(),
                    ResponseCode.ES_INDEX_QUERY_ERROR.getInfo(),
                    ResponseCode.ES_INDEX_QUERY_ERROR.getCategory());
        }
    }

    @Override
    public void delete(Long spuId) {
        try {
            elasticsearchClient.delete(d -> d
                    .index(Constants.EsIndex.SPU_INDEX)
                    .id(String.valueOf(spuId)));
        } catch (IOException e) {
            throw new AppException(
                    ResponseCode.ES_INDEX_DELETE_ERROR.getCode(),
                    ResponseCode.ES_INDEX_DELETE_ERROR.getInfo(),
                    ResponseCode.ES_INDEX_DELETE_ERROR.getCategory());
        }
    }

    @Override
    public SearchResult search(String keyword, String queryType, Integer page) {
        try {
            SearchRequest request = buildSearchRequest(keyword, queryType, page);
            SearchResponse<SpuIndexDoc> response = elasticsearchClient.search(request, SpuIndexDoc.class);
            List<SpuIndexDoc> items = response.hits().hits().stream()
                    .map(Hit::source)
                    .collect(Collectors.toList());
            long total = response.hits().total() != null ? response.hits().total().value() : 0;
            int totalPages = (int) ((total + pageSize - 1) / pageSize);
            return new SearchResult(items, (int) total, totalPages, page != null ? page : 1);
        } catch (IOException e) {
            throw new AppException(
                    ResponseCode.ES_INDEX_QUERY_ERROR.getCode(),
                    ResponseCode.ES_INDEX_QUERY_ERROR.getInfo(),
                    ResponseCode.ES_INDEX_QUERY_ERROR.getCategory());
        }
    }

    private SearchRequest buildSearchRequest(String keyword, String queryType, Integer page) {
        ProductQueryType type = ProductQueryType.of(queryType);
        int from = (page != null && page > 0 ? page - 1 : 0) * pageSize;

        Query query = buildQuery(keyword, type);
        SearchRequest.Builder builder = new SearchRequest.Builder()
                .index(Constants.EsIndex.SPU_INDEX)
                .query(query)
                .from(from)
                .size(pageSize);

        applySort(builder, type);
        return builder.build();
    }

    private Query buildQuery(String keyword, ProductQueryType type) {
        if (type == ProductQueryType.HOME) {
            return Query.of(q -> q.matchAll(m -> m));
        }
        if (type == ProductQueryType.ACTIVITY_ONLY) {
            return Query.of(q -> q.bool(BoolQuery.of(b -> b
                    .must(buildKeywordQuery(keyword))
                    .filter(f -> f.term(t -> t.field("activityStatus").value(1))))));
        }
        return buildKeywordQuery(keyword);
    }

    private Query buildKeywordQuery(String keyword) {
        if (keyword == null || keyword.trim().isEmpty()) {
            return Query.of(q -> q.matchAll(m -> m));
        }
        return Query.of(q -> q.multiMatch(m -> m
                .query(keyword)
                .fields("spuName", "tags")));
    }

    private void applySort(SearchRequest.Builder builder, ProductQueryType type) {
        switch (type) {
            case HOME:
                builder.sort(s -> s.field(f -> f.field("activityStatus").order(SortOrder.Desc)));
                builder.sort(s -> s.field(f -> f.field("sales").order(SortOrder.Desc)));
                break;
            case SALES_DESC:
                builder.sort(s -> s.field(f -> f.field("sales").order(SortOrder.Desc)));
                break;
            case PRICE_DESC:
                builder.sort(s -> s.field(f -> f.field("sortPrice").order(SortOrder.Desc)));
                break;
            case PRICE_ASC:
                builder.sort(s -> s.field(f -> f.field("sortPrice").order(SortOrder.Asc)));
                break;
            default:
                break;
        }
    }
}
