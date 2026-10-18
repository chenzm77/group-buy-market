package com.github.chenzm77.fulfillment.infrastructure.adapter.outbox;

import com.github.chenzm77.fulfillment.infrastructure.dao.mapper.MqOutboxMapper;
import com.github.chenzm77.fulfillment.infrastructure.dao.po.MqOutboxPO;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.mapping.ResultMapping;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** 使用真实 Mapper XML 检查 SQL/PO 对齐，不依赖运行中的数据库。 */
class OutboxMappingTest {
    @Test
    void mapper_readsAndWritesTraceContext_withoutSchemaVersion() throws Exception {
        Configuration configuration = new Configuration();
        String resource = "mybatis/mapper/MqOutboxMapper.xml";
        try (InputStream input = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(input);
            new XMLMapperBuilder(input, configuration, resource, configuration.getSqlFragments()).parse();
        }
        String namespace = MqOutboxMapper.class.getName();
        MqOutboxPO po = MqOutboxPO.builder().traceParent("parent").traceState("state").build();
        BoundSql insert = configuration.getMappedStatement(namespace + ".insert").getBoundSql(po);
        assertTrue(insert.getSql().contains("trace_parent, trace_state"));
        assertFalse(insert.getSql().contains("schema_version"));
        assertTrue(insert.getParameterMappings().stream().map(ParameterMapping::getProperty)
                .toList().containsAll(java.util.List.of("traceParent", "traceState")));
        for (ParameterMapping parameter : insert.getParameterMappings()) {
            assertTrue(configuration.newMetaObject(po).hasGetter(parameter.getProperty()), parameter.getProperty());
        }

        Map<String, String> columns = configuration.getResultMap(namespace + ".outboxMap")
                .getResultMappings().stream().collect(Collectors.toMap(ResultMapping::getProperty, ResultMapping::getColumn));
        assertEquals("trace_parent", columns.get("traceParent"));
        assertEquals("trace_state", columns.get("traceState"));
        assertFalse(columns.containsKey("schemaVersion"));
        // 重试和状态更新不能改写首次持久化的追踪上下文。
        for (String statement : java.util.List.of("updateToSent", "updateRetry")) {
            String update = configuration.getMappedStatement(namespace + "." + statement).getBoundSql(Map.of()).getSql();
            assertFalse(update.contains("trace_parent"));
            assertFalse(update.contains("trace_state"));
        }
    }

    @Test
    void createDdl_hasNullableTraceContextAndNoSchemaVersion() throws Exception {
        Path module = Path.of(System.getProperty("basedir", ".")).toAbsolutePath();
        String ddl = Files.readString(module.resolve("../docs/sql/v1.0/V100__fulfillment_schema.sql").normalize());
        String outbox = ddl.substring(ddl.indexOf("CREATE TABLE IF NOT EXISTS mq_outbox"));
        assertTrue(outbox.contains("trace_parent VARCHAR(512) NULL"));
        assertTrue(outbox.contains("trace_state VARCHAR(512) NULL"));
        assertFalse(outbox.contains("schema_version"));
        assertTrue(outbox.contains("UNIQUE KEY uk_fulfillment_outbox_dedup (message_type, dedup_key)"));
    }
}
