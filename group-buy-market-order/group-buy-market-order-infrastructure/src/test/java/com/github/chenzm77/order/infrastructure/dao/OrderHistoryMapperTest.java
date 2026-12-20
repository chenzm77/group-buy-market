package com.github.chenzm77.order.infrastructure.dao;

import com.github.chenzm77.order.infrastructure.dao.mapper.OrderMapper;
import com.github.chenzm77.order.infrastructure.dao.mapper.OrderItemMapper;
import com.github.chenzm77.order.infrastructure.dao.po.OrderItemPO;
import com.github.chenzm77.order.infrastructure.dao.po.OrderPO;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OrderHistoryMapperTest {
    @Test
    void userScopeSameSecondCursorAndSnapshotRoundTrip() throws Exception {
        var db = new JdbcDataSource();
        db.setURL("jdbc:h2:mem:history;MODE=MySQL");
        var config = new Configuration(new Environment("test", new JdbcTransactionFactory(), db));
        for (String name : List.of("OrderMapper", "OrderItemMapper")) {
            String mapper = "mybatis/mapper/" + name + ".xml";
            try (var input = Resources.getResourceAsStream(mapper)) {
                new XMLMapperBuilder(input, config, mapper, config.getSqlFragments()).parse();
            }
        }
        try (var session = new SqlSessionFactoryBuilder().build(config).openSession();
             var sql = session.getConnection().createStatement()) {
            sql.execute("""
                    CREATE TABLE t_order(id BIGINT, user_id BIGINT, create_time BIGINT, status VARCHAR,
                    after_sales_status VARCHAR, order_no VARCHAR, request_id VARCHAR, order_type VARCHAR,
                    spu_id BIGINT, sku_id BIGINT, activity_id BIGINT, team_id BIGINT, team_member_id BIGINT,
                    quantity INT, amount BIGINT, payable_amount BIGINT, original_amount BIGINT,
                    activity_discount_amount BIGINT, coupon_discount_amount BIGINT, address_id BIGINT,
                    payment_deadline_at BIGINT, system_refund_status VARCHAR, update_time BIGINT)
                    """);
            sql.execute("""
                    INSERT INTO t_order(id, user_id, create_time, status, after_sales_status) VALUES (11,1,120,'CREATED','NONE'), (10,1,120,'SHIPPED','NONE'),
                    (20,1,119,'ARRIVED','NONE'), (22,2,130,'ARRIVED','NONE'), (21,1,118,'CLOSED','REFUNDED')
                    """);
            var orders = session.getMapper(OrderMapper.class);
            assertEquals(List.of(11L, 10L), orders.selectUserOrders(1L, "ALL", null, null, 2)
                    .stream().map(OrderPO::getId).toList());
            assertEquals(List.of(10L, 20L), orders.selectUserOrders(1L, "WAIT_RECEIVE", 120L, 11L, 20)
                    .stream().map(OrderPO::getId).toList());
            assertEquals(21L, orders.selectUserOrders(1L, "AFTER_SALES", null, null, 20).getFirst().getId());
            sql.execute("""
                    CREATE TABLE t_order_item(order_id BIGINT, sku_id BIGINT, spu_name VARCHAR, image VARCHAR,
                    spec_description VARCHAR, quantity INT, original_unit_price BIGINT, deal_unit_price BIGINT,
                    original_subtotal BIGINT, activity_discount_subtotal BIGINT, deal_subtotal BIGINT,
                    create_time BIGINT, update_time BIGINT)
                    """);
            var items = session.getMapper(OrderItemMapper.class);
            var item = new OrderItemPO();
            item.setOrderId(11L);
            item.setSkuId(5L);
            item.setSpuName("短袖");
            item.setImage("blue.jpg");
            item.setSpecDescription("颜色：蓝");
            items.insertBatch(java.util.List.of(item));
            assertEquals(item, items.selectByOrderIds(List.of(11L, 10L)).getFirst());
            assertEquals(item, items.selectByOrderId(11L).getFirst());
        }
    }
}
