package com.github.chenzm77.goods.infrastructure.dao.mapper;

import com.github.chenzm77.goods.domain.activity.model.vo.ScheduledActivityPrice;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ScheduledActivityPricesTest {
    @Test
    void snapshotIncludesCurrentAndFutureEnabledActivitiesWithSaleablePrices() throws Exception {
        JdbcDataSource db = new JdbcDataSource();
        db.setURL("jdbc:h2:mem:schedule;MODE=MySQL");
        Configuration config = new Configuration(new Environment("test", new JdbcTransactionFactory(), db));
        String mapper = "mybatis/mapper/ActivityMapper.xml";
        try (var input = Resources.getResourceAsStream(mapper)) {
            new XMLMapperBuilder(input, config, mapper, config.getSqlFragments()).parse();
        }
        try (var session = new SqlSessionFactoryBuilder().build(config).openSession();
             var sql = session.getConnection().createStatement()) {
            sql.execute("CREATE TABLE activity(id BIGINT, spu_id BIGINT, status INT, start_time BIGINT, end_time BIGINT)");
            sql.execute("CREATE TABLE sku(id BIGINT, spu_id BIGINT, status INT, price BIGINT)");
            sql.execute("CREATE TABLE activity_item(activity_id BIGINT, sku_id BIGINT, seckill_price BIGINT)");
            sql.execute("""
                    INSERT INTO activity VALUES
                    (1,10,1,1,4000000000), (2,10,1,4000000001,4000000002),
                    (3,10,1,1,2), (4,10,0,1,4000000000), (5,10,2,1,4000000000), (6,11,1,1,4000000000)
                    """);
            sql.execute("INSERT INTO sku VALUES (101,10,1,9900), (102,10,0,5000), (103,11,1,5000)");
            sql.execute("INSERT INTO activity_item VALUES (1,101,7900), (1,102,100), (1,103,50), (2,102,100)");
            var prices = session.getMapper(ActivityMapper.class).selectScheduledPrices(10L);
            assertEquals(2, prices.size());
            assertEquals(new ScheduledActivityPrice(1L, 1L, 4000000000L, 7900L), prices.getFirst());
            assertEquals(new ScheduledActivityPrice(2L, 4000000001L, 4000000002L, null), prices.getLast());
        }
    }

    @Test
    void publicationChecksUseTheActualSpuAndIncludeFutureActivities() throws Exception {
        JdbcDataSource db = new JdbcDataSource();
        db.setURL("jdbc:h2:mem:publication;MODE=MySQL");
        Configuration config = new Configuration(new Environment("test", new JdbcTransactionFactory(), db));
        String mapper = "mybatis/mapper/SpuMapper.xml";
        try (var input = Resources.getResourceAsStream(mapper)) {
            new XMLMapperBuilder(input, config, mapper, config.getSqlFragments()).parse();
        }
        try (var session = new SqlSessionFactoryBuilder().build(config).openSession();
             var sql = session.getConnection().createStatement()) {
            sql.execute("CREATE TABLE spu(id BIGINT PRIMARY KEY, status INT)");
            sql.execute("CREATE TABLE activity(id BIGINT, spu_id BIGINT, status INT, end_time BIGINT)");
            sql.execute("CREATE TABLE sku(id BIGINT, spu_id BIGINT, status INT, price BIGINT)");
            sql.execute("CREATE TABLE activity_item(activity_id BIGINT, sku_id BIGINT, seckill_price BIGINT)");
            sql.execute("INSERT INTO spu VALUES (10,1), (11,0)");
            sql.execute("INSERT INTO activity VALUES (1,10,1,4000000000), (2,10,1,1), (3,10,0,4000000000)");
            sql.execute("INSERT INTO sku VALUES (101,10,1,9900), (102,10,0,5000)");
            sql.execute("INSERT INTO activity_item VALUES (1,102,800)");
            var checks = session.getMapper(SpuMapper.class);
            assertEquals(10L, checks.lockById(10L));
            assertEquals(10L, checks.lockBySku(101L));
            assertEquals(10L, checks.lockByActivity(1L));
            assertFalse(checks.publishedWithoutSku(11L));
            assertFalse(checks.publishedWithoutSku(10L));
            assertTrue(checks.enabledActivityWithoutSku(10L));
            sql.execute("INSERT INTO activity_item VALUES (1,101,800)");
            session.clearCache();
            assertFalse(checks.enabledActivityWithoutSku(10L));
            sql.execute("UPDATE sku SET status = 0 WHERE id = 101");
            session.clearCache();
            assertTrue(checks.publishedWithoutSku(10L));
            assertTrue(checks.enabledActivityWithoutSku(10L));
        }
    }
}
