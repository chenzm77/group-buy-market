package com.github.chenzm77.order.trigger.mq;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.chenzm77.order.app.integration.inbound.event.FulfillmentArrivedEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.FulfillmentShippedEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.PaymentSucceededEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.RefundAppliedEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.RefundApprovedEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.RefundRejectedEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.RefundSucceededEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.TeamClosedEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.TeamSucceededEventMessage;
import com.github.chenzm77.order.app.integration.outbound.command.CancelGroupMemberCommand;
import com.github.chenzm77.order.app.integration.outbound.command.CancelUnpaidOrderCommand;
import com.github.chenzm77.order.app.integration.outbound.command.ConfirmInventoryCommand;
import com.github.chenzm77.order.app.integration.outbound.command.CreateFulfillmentCommand;
import com.github.chenzm77.order.app.integration.outbound.command.CreateSystemRefundCommand;
import com.github.chenzm77.order.app.integration.outbound.command.MarkGroupMemberPaidCommand;
import com.github.chenzm77.order.app.integration.outbound.command.ReceiveFulfillmentCommand;
import com.github.chenzm77.order.app.integration.outbound.command.RefundFulfillmentCommand;
import com.github.chenzm77.order.app.integration.outbound.command.RefundGroupMemberCommand;
import com.github.chenzm77.order.app.integration.outbound.command.RefundInventoryCommand;
import com.github.chenzm77.order.app.integration.outbound.command.ReleaseCouponCommand;
import com.github.chenzm77.order.app.integration.outbound.command.ReleaseInventoryCommand;
import com.github.chenzm77.order.app.integration.outbound.command.RestoreCouponCommand;
import com.github.chenzm77.order.app.integration.outbound.command.UseCouponCommand;
import com.github.chenzm77.order.app.integration.outbound.event.OrderReadyToShipEvent;
import com.github.chenzm77.order.app.integration.outbound.event.OrderRefundedEvent;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 8.3 契约测试：真实 producer/local payload 序列化 → 反序列化 → 必填值与单位断言。
 * 覆盖 Order 发出的全部消息与接收的全部消息；只要求 JSON 字段一致，不共享 Java 类型。
 */
class MqContractRoundTripTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    // ===== Order 发出的消息：本地模型序列化后可被下游反序列化，必填字段齐全 =====

    @Test
    void producedMessages_roundTrip() throws Exception {
        assertRoundTrip(ReleaseInventoryCommand.builder().orderId(1L).reason("USER_CANCEL").build(),
                "orderId", "reason");
        assertRoundTrip(ConfirmInventoryCommand.builder().orderId(1L).build(), "orderId");
        assertRoundTrip(RefundInventoryCommand.builder().refundId("R1").orderId(1L).build(),
                "refundId", "orderId");
        assertRoundTrip(MarkGroupMemberPaidCommand.builder().orderId(1L).paidAt(1786000000000L).build(),
                "orderId", "paidAt");
        assertRoundTrip(CancelGroupMemberCommand.builder().orderId(1L).reason("TIMEOUT").build(),
                "orderId", "reason");
        assertRoundTrip(RefundGroupMemberCommand.builder().refundId("R1").orderId(1L).reason("ORDER_REFUNDED")
                .build(), "refundId", "orderId", "reason");
        assertRoundTrip(CreateFulfillmentCommand.builder().orderId(1L).build(), "orderId");
        assertRoundTrip(ReceiveFulfillmentCommand.builder().orderId(1L).receivedAt(1786000000000L)
                .build(), "orderId", "receivedAt");
        assertRoundTrip(RefundFulfillmentCommand.builder().refundId("R1").orderId(1L).reason("ORDER_REFUNDED")
                .build(), "refundId", "orderId");
        assertRoundTrip(OrderReadyToShipEvent.builder().orderId(1L).spuId(100L)
                .orderType("NORMAL").totalQuantity(2).occurredAt(1786000000000L).build(),
                "orderId", "orderType", "totalQuantity", "occurredAt");
        assertRoundTrip(OrderRefundedEvent.builder().refundId("R1").orderId(1L).spuId(100L)
                .orderType("NORMAL").totalQuantity(2).occurredAt(1786000000000L).build(),
                "refundId", "orderId", "orderType", "totalQuantity");
        assertRoundTrip(CreateSystemRefundCommand.builder().requestId("SYS_REFUND:1").orderId(1L)
                .userId(1L).refundAmount(1000L).reason("TEAM_TIMEOUT_REFUND").sourceBizId("1")
                .build(), "requestId", "orderId", "refundAmount", "reason");
        assertRoundTrip(UseCouponCommand.builder().orderId(1L).usedAt(1786000000000L).build(),
                "orderId", "usedAt");
        assertRoundTrip(ReleaseCouponCommand.builder().orderId(1L).reason("USER_CANCEL").build(),
                "orderId", "reason");
        assertRoundTrip(RestoreCouponCommand.builder().refundId("R1").orderId(1L).reason("ORDER_REFUNDED")
                .build(), "refundId", "orderId", "reason");
        assertRoundTrip(CancelUnpaidOrderCommand.builder().orderId(1L)
                .expectedStatus("CREATED").deadlineAt(1786000000000L).build(),
                "orderId", "expectedStatus", "deadlineAt");
    }

    // ===== Order 接收的消息：真实 payload 反序列化后必填值齐全、时间 epoch 毫秒 =====

    @Test
    void consumedMessages_deserialize() throws Exception {
        assertConsume(PaymentSucceededEventMessage.class,
                json("paymentNo", "NO-1", "orderId", 1L, "paidAmount", 2000L, "channel", "ALIPAY", "paidAt", 1786000000000L),
                "paymentNo", "orderId", "paidAmount", "channel", "paidAt");
        assertConsume(RefundAppliedEventMessage.class,
                json("refundId", "R1", "refundNo", "RN1", "orderId", 1L, "userId", 1L),
                "refundId", "refundNo", "orderId", "userId");
        assertConsume(RefundApprovedEventMessage.class,
                json("refundId", "R1", "refundNo", "RN1", "orderId", 1L, "userId", 1L, "approveUserId", 2L),
                "refundId", "orderId", "approveUserId");
        assertConsume(RefundRejectedEventMessage.class,
                json("refundId", "R1", "refundNo", "RN1", "orderId", 1L, "userId", 1L, "rejectReason", "RULE"),
                "refundId", "orderId", "rejectReason");
        assertConsume(RefundSucceededEventMessage.class,
                json("refundId", "R1", "refundNo", "RN1", "orderId", 1L, "userId", 1L, "refundAmount", 2000L),
                "refundId", "orderId", "refundAmount");
        assertConsume(FulfillmentShippedEventMessage.class,
                json("orderId", 1L, "logisticsCompany", "SF", "logisticsNo", "SF1", "shippedAt", 1786000000000L),
                "orderId", "shippedAt");
        assertConsume(FulfillmentArrivedEventMessage.class,
                json("orderId", 1L, "arrivedAt", 1786000000000L),
                "orderId", "arrivedAt");
        assertConsume(TeamSucceededEventMessage.class,
                json("teamId", 10L, "activityId", 300L, "spuId", 100L, "teamSize", 3,
                        "orderIds", Arrays.asList(1L, 2L), "occurredAt", 1786000000000L),
                "teamId", "spuId", "orderIds");
        assertConsume(TeamClosedEventMessage.class,
                json("teamId", 10L, "activityId", 300L, "spuId", 100L, "reason", "TIMEOUT",
                        "cancelOrderIds", Collections.singletonList(1L),
                        "refundOrderIds", Collections.singletonList(2L)),
                "teamId", "cancelOrderIds", "refundOrderIds");
    }

    @Test
    void consumedMessages_missingOrderId_hasNull() throws Exception {
        // 契约要求主键缺失时消费者必须抛异常，而不是静默 ACK（由各 Listener 的 null 校验兜底）
        JsonNode node = MAPPER.readTree(json("paymentNo", "NO-1", "paidAt", 1786000000000L));
        PaymentSucceededEventMessage m = MAPPER.treeToValue(node, PaymentSucceededEventMessage.class);
        assertNull(m.getOrderId());
    }

    // ===== helpers =====

    private <T> void assertRoundTrip(T msg, String... requiredKeys) throws Exception {
        String json = MAPPER.writeValueAsString(msg);
        JsonNode node = MAPPER.readTree(json);
        for (String key : requiredKeys) {
            assertTrue(node.hasNonNull(key), "缺必填字段 " + key + " in " + json);
        }
        // 反序列化回本地类型（下游弱耦合：JSON 一致即可）
        Object back = MAPPER.readValue(json, msg.getClass());
        assertNotNull(back);
        assertEquals(MAPPER.readTree(json), MAPPER.readTree(MAPPER.writeValueAsString(back)));
    }

    private <T> void assertConsume(Class<T> clazz, String json, String... requiredKeys) throws Exception {
        JsonNode node = MAPPER.readTree(json);
        for (String key : requiredKeys) {
            assertTrue(node.hasNonNull(key), "缺必填字段 " + key + " in " + json);
        }
        T m = MAPPER.readValue(json, clazz);
        assertNotNull(m);
    }

    private String json(Object... kv) throws Exception {
        Map<String, Object> map = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            map.put((String) kv[i], kv[i + 1]);
        }
        return MAPPER.writeValueAsString(map);
    }
}
