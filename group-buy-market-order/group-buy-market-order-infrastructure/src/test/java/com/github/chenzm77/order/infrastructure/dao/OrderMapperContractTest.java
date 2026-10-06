package com.github.chenzm77.order.infrastructure.dao;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class OrderMapperContractTest {

    @Test
    void orderInsertPersistsPreallocatedPrimaryKey() throws Exception {
        String xml = resource("mybatis/mapper/OrderMapper.xml");
        assertTrue(xml.contains("INSERT INTO t_order (id, order_no, request_id"));
        assertTrue(xml.contains("VALUES (#{id}, #{orderNo}, #{requestId}"));
        assertFalse(xml.contains("<insert id=\"insert\" useGeneratedKeys=\"true\""));
    }

    @Test
    void leaseAcquireRenewAndCommitRespectDecisionDeadline() throws Exception {
        String xml = resource("mybatis/mapper/OrderCreationProcessMapper.xml");
        assertTrue(xml.contains("decision_deadline &gt; #{nowSeconds}"));
        assertTrue(xml.contains("#{newLeaseUntil} &lt;= decision_deadline"));
        assertTrue(xml.contains("lease_until &gt;= #{nowSeconds} AND decision_deadline &gt; #{nowSeconds}"));
    }

    private String resource(String path) throws Exception {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        }
    }
}
