package com.github.chenzm77.order.infrastructure.dao;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Guards the recovery-critical SQL fields that mock-only Saga tests cannot see. */
class OrderCreationSagaMapperContractTest {

    @Test
    void updatePersistsRecoveryIdsAndUsesOptimisticLock() throws Exception {
        String xml = readResource("mapper/OrderCreationSagaMapper.xml");

        assertTrue(xml.contains("order_id = #{orderId}"));
        assertTrue(xml.contains("order_inventory_id = #{orderInventoryId}"));
        assertTrue(xml.contains("team_id = #{teamId}"));
        assertTrue(xml.contains("team_member_id = #{teamMemberId}"));
        assertTrue(xml.contains("user_coupon_id = #{userCouponId}"));
        assertTrue(xml.contains("WHERE id = #{id} AND version = #{version}"));
        assertTrue(xml.contains("SELECT * FROM t_order_create_saga WHERE request_id = #{requestId} FOR UPDATE"));
    }

    private String readResource(String path) throws Exception {
        try (InputStream input = Thread.currentThread().getContextClassLoader().getResourceAsStream(path)) {
            if (input == null) {
                throw new AssertionError("Missing resource: " + path);
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                output.write(buffer, 0, read);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
