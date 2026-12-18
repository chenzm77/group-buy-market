package com.github.chenzm77.fulfillment.infrastructure.adapter.outbox;

import com.github.chenzm77.fulfillment.infrastructure.dao.mapper.MqOutboxMapper;
import com.github.chenzm77.fulfillment.infrastructure.dao.po.MqOutboxPO;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.messaging.Message;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 使用本服务真实 DDL、Mapper、Writer 和 Spring 本地事务验证原子提交，不需要外部数据库。 */
class OutboxTransactionTest {
    private JdbcTemplate jdbc;
    private TransactionTemplate transaction;
    private OutboxRepository repository;
    private OutboxWriter writer;
    private OutboxDispatcher dispatcher;

    @BeforeEach
    void setUp() throws Exception {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:outbox_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(dataSource);
        String ddl = Files.readString(Path.of(System.getProperty("basedir", "."))
                .resolve("../docs/sql/v1.0/V100__fulfillment_schema.sql").normalize());
        int start = ddl.indexOf("CREATE TABLE IF NOT EXISTS mq_outbox");
        String outboxDdl = ddl.substring(start, ddl.indexOf(";", start) + 1)
                .replaceAll("ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='[^']*'", "");
        jdbc.execute(outboxDdl);
        jdbc.execute("CREATE TABLE business_marker (id BIGINT PRIMARY KEY)");

        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setMapperLocations(new ClassPathResource("mybatis/mapper/MqOutboxMapper.xml"));
        MqOutboxMapper mapper = new SqlSessionTemplate(factory.getObject()).getMapper(MqOutboxMapper.class);
        repository = new OutboxRepository();
        ReflectionTestUtils.setField(repository, "mapper", mapper);
        dispatcher = mock(OutboxDispatcher.class);
        writer = new OutboxWriter();
        ReflectionTestUtils.setField(writer, "repository", repository);
        ReflectionTestUtils.setField(writer, "dispatcher", dispatcher);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
    }

    @AfterEach
    void tearDown() {
        jdbc.execute("SHUTDOWN");
    }

    @Test
    void commitsBusinessAndMultipleMessagesTogether_thenDispatches() {
        String[] ids = new String[2];
        SpanContext origin = SpanContext.create("11111111111111111111111111111111", "1111111111111111",
                TraceFlags.getSampled(), TraceState.getDefault());
        try (Scope scope = Context.root().with(Span.wrap(origin)).makeCurrent()) {
            transaction.executeWithoutResult(status -> {
                jdbc.update("INSERT INTO business_marker VALUES (1)");
                ids[0] = publish("FirstEvent", "first");
                ids[1] = publish("SecondEvent", "second");
                verifyNoInteractions(dispatcher);
            });
        }
        assertEquals(1, count("business_marker"));
        assertEquals(2, count("mq_outbox"));
        verify(dispatcher).dispatchAsync(ids[0]);
        verify(dispatcher).dispatchAsync(ids[1]);
        MqOutboxPO stored = repository.findById(ids[0]);
        assertEquals("00-11111111111111111111111111111111-1111111111111111-01", stored.getTraceParent());
        assertEquals("PENDING", stored.getStatus());
    }

    @Test
    void rollbackRemovesBusinessAndAllMessages_withoutDispatch() {
        assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO business_marker VALUES (1)");
            publish("FirstEvent", "first");
            publish("SecondEvent", "second");
            throw new IllegalStateException("business failed");
        }));
        assertEquals(0, count("business_marker"));
        assertEquals(0, count("mq_outbox"));
        verifyNoInteractions(dispatcher);
    }

    @Test
    void outboxInsertFailureRollsBackBusiness() {
        jdbc.execute("DROP TABLE mq_outbox");
        assertThrows(RuntimeException.class, () -> transaction.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO business_marker VALUES (1)");
            publish("FirstEvent", "first");
        }));
        assertEquals(0, count("business_marker"));
        verifyNoInteractions(dispatcher);
    }

    @Test
    void businessDedupKeepsOnePersistedMessageAndOneDispatch() {
        String id = transaction.execute(status -> {
            String first = publish("FirstEvent", "first");
            assertNull(publish("FirstEvent", "first"));
            return first;
        });
        assertEquals(1, count("mq_outbox"));
        verify(dispatcher).dispatchAsync(id);
        verifyNoMoreInteractions(dispatcher);
    }

    @Test
    void brokerFailureAfterCommitLeavesDurableRetry_thenScanSendsSameMessage() {
        RocketMQTemplate template = mock(RocketMQTemplate.class);
        OutboxDispatcher realDispatcher = new OutboxDispatcher();
        ReflectionTestUtils.setField(realDispatcher, "repository", repository);
        ReflectionTestUtils.setField(realDispatcher, "rocketMQTemplate", template);
        ReflectionTestUtils.setField(writer, "dispatcher", realDispatcher);
        when(template.syncSend(anyString(), any(Message.class), anyLong()))
                .thenThrow(new IllegalStateException("broker unavailable"))
                .thenReturn(sent());
        String id = transaction.execute(status -> {
            jdbc.update("INSERT INTO business_marker VALUES (1)");
            return publish("FirstEvent", "first");
        });
        assertEquals(1, count("business_marker"));
        realDispatcher.shutdown(); // 等待独立投递线程完成第一次发送和退避记录提交。
        MqOutboxPO failed = repository.findById(id);
        assertEquals("PENDING", failed.getStatus());
        assertEquals(1, failed.getRetryCount());
        assertNotNull(failed.getNextRetryTime());
        jdbc.update("UPDATE mq_outbox SET next_retry_time=0 WHERE message_id=?", id);
        assertEquals(1, realDispatcher.dispatchDue(100));
        assertEquals("SENT", repository.findById(id).getStatus());
        verify(template, times(2)).syncSend(eq("fulfillment-event-topic:FirstEvent"),
                argThat((Message<?> message) -> id.equals(message.getHeaders().get("messageId"))), anyLong());
    }

    private String publish(String tag, String dedup) {
        return writer.publish("fulfillment-event-topic", tag, Map.of("orderId", 1L), "1", dedup, "1");
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private static SendResult sent() {
        SendResult result = new SendResult();
        result.setSendStatus(org.apache.rocketmq.client.producer.SendStatus.SEND_OK);
        return result;
    }
}
