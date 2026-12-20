package com.github.chenzm77.search.infrastructure.adapter.index;

import java.util.concurrent.CompletableFuture;
import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.SortOrder;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch.core.SearchRequest;
import co.elastic.clients.elasticsearch.ElasticsearchAsyncClient;
import co.elastic.clients.elasticsearch.core.UpdateRequest;
import co.elastic.clients.elasticsearch.core.search.Hit;
import co.elastic.clients.json.JsonData;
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
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
public class SpuIndexRepositoryImpl implements SpuIndexRepository {

    @Resource
    private ElasticsearchClient elasticsearchClient;

    @Resource
    private ElasticsearchAsyncClient elasticsearchAsyncClient;

    @Value("${search.page-size:20}")
    private int pageSize;

    @Override
    public void upsertProduct(SpuIndexDoc doc) {
        try {
            // 文档不存在时才用 Goods 的完整快照初始化。冲突重试时 ES 会在最新文档上合并商品字段。
            elasticsearchClient.update(productUpdate(doc), SpuIndexDoc.class);
        } catch (IOException e) {
            throw new AppException(
                    ResponseCode.ES_INDEX_SAVE_ERROR.getCode(),
                    ResponseCode.ES_INDEX_SAVE_ERROR.getInfo(),
                    ResponseCode.ES_INDEX_SAVE_ERROR.getCategory());
        }
    }

    // 明确列出基础信息，允许清空图片、标签等旧值。销量和投影版本只由销量事件更新。
    static UpdateRequest<SpuIndexDoc, Void> productUpdate(SpuIndexDoc doc) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("spuId", doc.getSpuId());
        fields.put("productVersion", doc.getProductVersion());
        fields.put("spuName", doc.getSpuName());
        fields.put("tags", doc.getTags());
        fields.put("mainImage", doc.getMainImage());
        fields.put("minPrice", doc.getMinPrice());
        fields.put("pricePeriods", doc.getPricePeriods());
        fields.put("status", doc.getStatus());
        fields.put("createTime", doc.getCreateTime());
        return UpdateRequest.of(update -> update.index(Constants.EsIndex.SPU_INDEX)
                .id(doc.getSpuId().toString()).retryOnConflict(3).upsert(doc)
                .script(script -> script.inline(inline -> inline.source("""
                        if (ctx._source.productVersion == null || params.product.productVersion > ctx._source.productVersion) {
                            ctx._source.putAll(params.product);
                        } else {
                            ctx.op = 'noop';
                        }
                        """).params("product", JsonData.of(fields)))));
    }

    @Override
    public boolean updateSalesIfPresent(Long spuId, long sales, long version) {
        try {
            writeSales(salesUpdate(spuId, sales, version, null));
            return true;
        } catch (ElasticsearchException error) {
            if ("document_missing_exception".equals(error.error().type())) return false;
            throw error;
        }
    }

    @Override
    public void upsertSales(SpuIndexDoc initial) {
        writeSales(salesUpdate(initial.getSpuId(), initial.getSales(), initial.getProjectionVersion(), initial));
    }

    // 正常销量事件不回源。只有缺档补建才提供 upsert，若已并发建档，ES 仍只执行销量脚本。
    static UpdateRequest<SpuIndexDoc, Void> salesUpdate(Long spuId, long sales, long version, SpuIndexDoc initial) {
        var update = new UpdateRequest.Builder<SpuIndexDoc, Void>()
                .index(Constants.EsIndex.SPU_INDEX).id(spuId.toString()).retryOnConflict(3)
                .script(script -> script.inline(inline -> inline.source("""
                        if (ctx._source.projectionVersion == null || params.version > ctx._source.projectionVersion) {
                            ctx._source.sales = params.sales;
                            ctx._source.projectionVersion = params.version;
                        } else {
                            ctx.op = 'noop';
                        }
                        """).params("sales", JsonData.of(sales)).params("version", JsonData.of(version))));
        if (initial != null) update.upsert(initial);
        return update.build();
    }

    private void writeSales(UpdateRequest<SpuIndexDoc, Void> update) {
        try {
            elasticsearchClient.update(update, SpuIndexDoc.class);
        } catch (IOException error) {
            throw new AppException(ResponseCode.ES_INDEX_SAVE_ERROR.getCode(), ResponseCode.ES_INDEX_SAVE_ERROR.getInfo(),
                    ResponseCode.ES_INDEX_SAVE_ERROR.getCategory());
        }
    }

    @Override
    public CompletableFuture<SearchResult> searchAsync(String keyword, String queryType, Integer page, long queryTime) {
        SearchRequest request = buildSearchRequest(keyword, queryType, page, queryTime);
        long start = System.nanoTime();
        return elasticsearchAsyncClient.search(request, SpuIndexDoc.class).handle((response, error) -> {
            long elapsedMs = (System.nanoTime() - start) / 1_000_000;
            if (error != null) {
                log.warn("event=search.es.failed elapsedMs={}", elapsedMs, error);
                throw new AppException(ResponseCode.ES_INDEX_QUERY_ERROR.getCode(),
                        ResponseCode.ES_INDEX_QUERY_ERROR.getInfo(), ResponseCode.ES_INDEX_QUERY_ERROR.getCategory());
            }
            log.debug("event=search.es.completed elapsedMs={} tookMs={}", elapsedMs, response.took());
            List<SpuIndexDoc> items = response.hits().hits().stream().map(Hit::source).toList();
            long total = response.hits().total() != null ? response.hits().total().value() : 0;
            int totalPages = (int) ((total + pageSize - 1) / pageSize);
            return new SearchResult(items, (int) total, totalPages, page != null ? page : 1);
        });
    }

    SearchRequest buildSearchRequest(String keyword, String queryType, Integer page, long queryTime) {
        ProductQueryType type = ProductQueryType.of(queryType);
        int from = (page != null && page > 0 ? page - 1 : 0) * pageSize;

        Query currentPeriod = currentPricePeriod(queryTime);
        // 所有检索模式都在分页和排序之前排除草稿、下架和已删除的商品。
        Query query = Query.of(q -> q.bool(b -> b
                .filter(f -> f.term(t -> t.field("status").value(1L)))
                .must(buildQuery(keyword, type, currentPeriod))));
        SearchRequest.Builder builder = new SearchRequest.Builder()
                .index(Constants.EsIndex.SPU_INDEX)
                .query(query)
                .from(from)
                .size(pageSize);

        applySort(builder, type, currentPeriod);
        return builder.build();
    }

    private Query currentPricePeriod(long queryTime) {
        JsonData time = JsonData.of(queryTime);
        return Query.of(q -> q.bool(b -> b
                .filter(f -> f.range(r -> r.field("pricePeriods.startTime").lte(time)))
                .filter(f -> f.range(r -> r.field("pricePeriods.endTime").gte(time)))));
    }

    private Query buildQuery(String keyword, ProductQueryType type, Query currentPeriod) {
        if (type != ProductQueryType.HOME && type != ProductQueryType.ACTIVITY_ONLY) {
            return buildKeywordQuery(keyword);
        }
        Query activeGroup = Query.of(q -> q.nested(n -> n.path("pricePeriods").query(inner -> inner.bool(b -> b
                .filter(currentPeriod).filter(f -> f.exists(e -> e.field("pricePeriods.activityId")))))));
        if (type == ProductQueryType.HOME) {
            // 一个固定加分把活动商品排在前面，同组再按销量排序。
            return Query.of(q -> q.bool(b -> b.filter(f -> f.matchAll(m -> m))
                    .should(clause -> clause.constantScore(c -> c.filter(activeGroup)))));
        }
        return Query.of(q -> q.bool(b -> b.must(buildKeywordQuery(keyword)).filter(activeGroup)));
    }

    private Query buildKeywordQuery(String keyword) {
        if (keyword == null || keyword.trim().isEmpty()) {
            return Query.of(q -> q.matchAll(m -> m));
        }
        return Query.of(q -> q.multiMatch(m -> m
                .query(keyword)
                .fields("spuName", "tags")));
    }

    private void applySort(SearchRequest.Builder builder, ProductQueryType type, Query currentPeriod) {
        switch (type) {
            case HOME:
                builder.sort(s -> s.score(score -> score.order(SortOrder.Desc)));
                builder.sort(s -> s.field(f -> f.field("sales").order(SortOrder.Desc)));
                break;
            case SALES_DESC:
                builder.sort(s -> s.field(f -> f.field("sales").order(SortOrder.Desc)));
                break;
            case PRICE_DESC:
            case PRICE_ASC:
                SortOrder order = type == ProductQueryType.PRICE_ASC ? SortOrder.Asc : SortOrder.Desc;
                builder.sort(s -> s.field(f -> f.field("pricePeriods.price").order(order).missing(m -> m.stringValue("_last"))
                        .nested(n -> n.path("pricePeriods").filter(currentPeriod))));
                break;
            default:
                builder.sort(s -> s.score(score -> score.order(SortOrder.Desc)));
        }
        builder.sort(s -> s.field(f -> f.field("spuId").order(SortOrder.Asc)));
    }
}
