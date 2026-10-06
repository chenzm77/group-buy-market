package com.github.chenzm77.marketing.infrastructure.dao;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertTrue;

class MarketingMapperContractTest {

    @Test
    void couponCasSqlEnforcesFirstReservationAndOrderOwnership() throws IOException {
        String xml;
        try (java.io.InputStream in = getClass().getClassLoader()
                .getResourceAsStream("mybatis/mapper/MarketingMapper.xml")) {
            if (in == null) {
                throw new IllegalStateException("MarketingMapper.xml not found");
            }
            xml = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertTrue(xml.contains("reservation_order_id IS NULL"));
        assertTrue(xml.contains("status IN ('RESERVING','LOCKED')"));
        assertTrue(xml.contains("status IN ('USED','RESERVING','LOCKED')"));
        assertTrue(count(xml, "reservation_order_id = #{orderId}") >= 4);
    }

    private int count(String value, String token) {
        int result = 0;
        int index = 0;
        while ((index = value.indexOf(token, index)) >= 0) {
            result++;
            index += token.length();
        }
        return result;
    }
}
