package com.github.chenzm77.order.trigger.mq;

import com.alibaba.fastjson.JSON;
import com.github.chenzm77.order.app.process.model.OrderCreationProcessState;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.order.model.valueobject.ShippingAddress;
import com.github.chenzm77.order.infrastructure.adapter.repository.OrderCreationProcessRepositoryImpl;
import com.github.chenzm77.order.infrastructure.adapter.repository.OrderRepositoryImpl;
import com.github.chenzm77.order.infrastructure.dao.mapper.OrderCreationProcessMapper;
import com.github.chenzm77.order.infrastructure.dao.mapper.OrderItemMapper;
import com.github.chenzm77.order.infrastructure.dao.mapper.OrderMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "ORDER_TEST_MYSQL_URL", matches = ".+")
class OrderSettlementMySqlTest {
    @Test
    void addressSnapshotsRoundTripAndPastRefundEventsCannotOverwriteNewerStatus() throws Exception {
        var dataSource = new DriverManagerDataSource(System.getenv("ORDER_TEST_MYSQL_URL"),
                System.getenv().getOrDefault("ORDER_TEST_MYSQL_USER", "root"),
                System.getenv().getOrDefault("ORDER_TEST_MYSQL_PASSWORD", ""));
        new ResourceDatabasePopulator(new FileSystemResource("../docs/sql/v1.0/V100__order_schema.sql")).execute(dataSource);
        var factory = new SqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setMapperLocations(new ClassPathResource("mybatis/mapper/OrderMapper.xml"),
                new ClassPathResource("mybatis/mapper/OrderItemMapper.xml"),
                new ClassPathResource("mybatis/mapper/OrderCreationProcessMapper.xml"));
        var session = new SqlSessionTemplate(factory.getObject());
        var orders = new OrderRepositoryImpl();
        var processes = new OrderCreationProcessRepositoryImpl();
        ReflectionTestUtils.setField(orders, "orderMapper", session.getMapper(OrderMapper.class));
        ReflectionTestUtils.setField(orders, "orderItemMapper", session.getMapper(OrderItemMapper.class));
        ReflectionTestUtils.setField(processes, "mapper", session.getMapper(OrderCreationProcessMapper.class));

        long orderId = System.currentTimeMillis();
        String requestId = UUID.randomUUID().toString();
        var address = new ShippingAddress("receiver", "13800000000", "p", "c", "d", "first street");
        var process = OrderCreationProcessState.builder().orderId(orderId).requestId(requestId).userId(9L)
                .orderType("NORMAL").requestFingerprint("fingerprint").requestSnapshotJson("{}")
                .priceSnapshotJson("{}").addressSnapshotJson(JSON.toJSONString(address))
                .payableAmount(900L).quoteExpireAt(2000L).status("TRYING").ownerToken("owner")
                .leaseUntil(2L).decisionDeadline(2L).lastProgressAt(1L).retryCount(0).version(0L).createTime(1L).updateTime(1L).build();
        assertTrue(processes.saveIfAbsent(process));
        assertEquals(address, JSON.parseObject(processes.findByRequestId(requestId).getAddressSnapshotJson(), ShippingAddress.class));

        var order = Order.builder().id(orderId).orderNo(requestId.replace("-", "")).requestId(requestId)
                .userId(9L).orderType("NORMAL").spuId(10L).addressId(11L).shippingAddress(address)
                .amount(900L).originalAmount(900L).payableAmount(900L).activityDiscountAmount(0L)
                .couponDiscountAmount(0L).priceRuleVersion("PRICE_RULE_V1").priceSnapshotJson("{}")
                .version(0L).status("RECEIVED").createTime(1L).updateTime(1L).build();
        orders.save(order);
        assertEquals(1, orders.updateAfterSales(orderId, 5L, "REFUNDED"));
        assertEquals(0, orders.updateAfterSales(orderId, 3L, "PROCESSING"));
        Order persisted = orders.findById(orderId);
        assertEquals("RECEIVED", persisted.getStatus());
        assertEquals("REFUNDED", persisted.getAfterSalesStatus());
        assertEquals(address, persisted.getShippingAddress());

        assertEquals("NONE", persisted.getSystemRefundStatus());
        assertTrue(persisted.startSystemRefund("PAYMENT_AFTER_DEADLINE"));
        assertTrue(persisted.recordSystemRefundFailure(1L));
        orders.saveSystemRefund(persisted);

        var failed = orders.findFailedSystemRefunds(orderId - 1L, 1).getFirst();
        assertEquals(orderId, failed.getId());
        assertEquals("SYS_" + orderId, failed.getSystemRefundNo());
        assertEquals("PAYMENT_AFTER_DEADLINE", failed.getSystemRefundReason());
        assertEquals(900L, failed.getPayableAmount());
        assertTrue(orders.findFailedSystemRefunds(orderId, 1).stream().noneMatch(row -> row.getId() == orderId));
        assertTrue(failed.retrySystemRefund(1L));
        orders.saveSystemRefund(failed);
        assertEquals(2L, orders.findById(orderId).getSystemRefundVersion());
        assertEquals("REFUNDED", orders.findById(orderId).getAfterSalesStatus());
    }
}
