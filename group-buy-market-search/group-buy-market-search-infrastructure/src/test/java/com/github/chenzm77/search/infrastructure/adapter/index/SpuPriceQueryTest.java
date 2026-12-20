package com.github.chenzm77.search.infrastructure.adapter.index;

import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.chenzm77.search.domain.index.model.aggregate.PricePeriod;
import com.github.chenzm77.search.domain.index.model.aggregate.SpuIndexDoc;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;

class SpuPriceQueryTest {
    private final SpuIndexRepositoryImpl repository = new SpuIndexRepositoryImpl();

    @Test
    void bothPriceSortsApplyTimeToTheSameNestedPeriodBeforePagination() {
        ReflectionTestUtils.setField(repository, "pageSize", 20);
        for (String order : List.of("asc", "desc")) {
            var request = repository.buildSearchRequest("牛奶", "PRICE_" + order, 2, 100);
            assertEquals(20, request.from());
            assertEquals(20, request.size());
            var sort = request.sort().getFirst().field();
            assertEquals("pricePeriods.price", sort.field());
            assertEquals(order, sort.order().jsonValue());
            assertEquals("pricePeriods", sort.nested().path());
            assertEquals("_last", sort.missing().stringValue());
            assertTimeFilter(sort.nested().filter());
        }
    }

    @Test
    void activityFilterAndHomeRankRequireTheActivityIdAndBothBoundsInOnePeriod() {
        var activityOnly = repository.buildSearchRequest("牛奶", "ACTIVITY_ONLY", 1, 100);
        var home = repository.buildSearchRequest(null, "HOME", 1, 100);
        for (Query active : List.of(activityOnly.query().bool().must().getFirst().bool().filter().getFirst(),
                home.query().bool().must().getFirst().bool().should().getFirst().constantScore().filter())) {
            assertEquals("pricePeriods", active.nested().path());
            var filters = active.nested().query().bool().filter();
            assertTimeFilter(filters.getFirst());
            assertEquals("pricePeriods.activityId", filters.getLast().exists().field());
        }
        assertEquals("status", home.query().bool().filter().getFirst().term().field());
        assertTrue(home.sort().getFirst().isScore());
        assertEquals("sales", home.sort().get(1).field().field());
    }

    @Test
    void scheduleSurvivesAnIndexDocumentRoundTrip() throws Exception {
        var mapper = new ObjectMapper();
        var doc = SpuIndexDoc.builder().spuId(1L).pricePeriods(List.of(
                new PricePeriod(0, 99, null, 5900L), new PricePeriod(100, Long.MAX_VALUE, 2L, 7900L))).build();
        assertEquals(doc, mapper.readValue(mapper.writeValueAsBytes(doc), SpuIndexDoc.class));
    }

    private void assertTimeFilter(Query filter) {
        var ranges = filter.bool().filter();
        assertEquals("pricePeriods.startTime", ranges.getFirst().range().field());
        assertEquals("100", ranges.getFirst().range().lte().toString());
        assertEquals("pricePeriods.endTime", ranges.getLast().range().field());
        assertEquals("100", ranges.getLast().range().gte().toString());
    }

    @Test
    void productRefreshNeverWritesSalesOrItsVersion() {
        var snapshot = SpuIndexDoc.builder()
                .spuId(42L).productVersion(7L).spuName("新名称").sales(10L).projectionVersion(1L).build();
        var request = SpuIndexRepositoryImpl.productUpdate(snapshot);
        assertSame(snapshot, request.upsert());
        assertNull(request.doc());
        var script = request.script().inline();
        assertTrue(script.source().contains("params.product.productVersion > ctx._source.productVersion"));
        var fields = script.params().get("product").to(java.util.Map.class);
        assertEquals("新名称", fields.get("spuName"));
        assertFalse(fields.containsKey("sales"));
        assertFalse(fields.containsKey("projectionVersion"));
        assertTrue(request.retryOnConflict() > 0);
    }

    @Test
    void onlyMissingSalesProjectionSuppliesAnInitialDocument() {
        var event = SpuIndexRepositoryImpl.salesUpdate(42L, 20L, 2L, null);
        assertNull(event.upsert());
        assertNull(event.doc());
        var initial = SpuIndexDoc.builder().spuId(42L).sales(20L).projectionVersion(2L).build();
        var recovery = SpuIndexRepositoryImpl.salesUpdate(42L, 20L, 2L, initial);
        assertSame(initial, recovery.upsert());
        assertNull(recovery.doc());
        assertEquals(event.script().inline().source(), recovery.script().inline().source());
        assertTrue(recovery.script().inline().source().contains("params.version > ctx._source.projectionVersion"));
    }
}
