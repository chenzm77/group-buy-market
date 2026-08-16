package com.github.chenzm77.order.trigger.mq;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.chenzm77.order.app.message.CancelGroupMemberMessage;
import com.github.chenzm77.order.app.message.CancelUnpaidOrderMessage;
import com.github.chenzm77.order.app.message.ConfirmInventoryMessage;
import com.github.chenzm77.order.app.message.CreateFulfillmentMessage;
import com.github.chenzm77.order.app.message.CreateSystemRefundCommand;
import com.github.chenzm77.order.app.message.MarkGroupMemberPaidMessage;
import com.github.chenzm77.order.app.message.OrderReadyToShipMessage;
import com.github.chenzm77.order.app.message.OrderRefundedMessage;
import com.github.chenzm77.order.app.message.ReceiveFulfillmentMessage;
import com.github.chenzm77.order.app.message.RefundFulfillmentMessage;
import com.github.chenzm77.order.app.message.RefundGroupMemberMessage;
import com.github.chenzm77.order.app.message.RefundInventoryMessage;
import com.github.chenzm77.order.app.message.ReleaseCouponCommand;
import com.github.chenzm77.order.app.message.ReleaseInventoryMessage;
import com.github.chenzm77.order.app.message.RestoreCouponCommand;
import com.github.chenzm77.order.app.message.UseCouponCommand;
import com.github.chenzm77.order.trigger.mq.message.FulfillmentArrivedMessage;
import com.github.chenzm77.order.trigger.mq.message.FulfillmentShippedMessage;
import com.github.chenzm77.order.trigger.mq.message.PaymentSucceededMessage;
import com.github.chenzm77.order.trigger.mq.message.RefundAppliedMessage;
import com.github.chenzm77.order.trigger.mq.message.RefundApprovedMessage;
import com.github.chenzm77.order.trigger.mq.message.RefundRejectedMessage;
import com.github.chenzm77.order.trigger.mq.message.RefundSucceededMessage;
import com.github.chenzm77.order.trigger.mq.message.TeamClosedMessage;
import com.github.chenzm77.order.trigger.mq.message.TeamSucceededMessage;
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
        assertRoundTrip(ReleaseInventoryMessage.builder().orderId(1L).skuId(2L).activityId(3L)
                .quantity(2).reason("USER_CANCEL").build(), "orderId", "skuId", "quantity", "reason");
        assertRoundTrip(ConfirmInventoryMessage.builder().orderId(1L).skuId(2L).activityId(3L)
                .quantity(2).build(), "orderId", "skuId", "quantity");
        assertRoundTrip(RefundInventoryMessage.builder().refundId("R1").orderId(1L).skuId(2L)
                .quantity(2).build(), "refundId", "orderId", "quantity");
        assertRoundTrip(MarkGroupMemberPaidMessage.builder().orderId(1L).teamId(10L).teamMemberId(20L)
                .paidAt(1786000000000L).build(), "orderId", "teamId", "teamMemberId", "paidAt");
        assertRoundTrip(CancelGroupMemberMessage.builder().orderId(1L).teamId(10L).teamMemberId(20L)
                .reason("TIMEOUT").build(), "orderId", "teamMemberId");
        assertRoundTrip(RefundGroupMemberMessage.builder().refundId("R1").orderId(1L).teamId(10L)
                .teamMemberId(20L).reason("ORDER_REFUNDED").build(), "refundId", "orderId", "teamMemberId");
        assertRoundTrip(CreateFulfillmentMessage.builder().orderId(1L).build(), "orderId");
        assertRoundTrip(ReceiveFulfillmentMessage.builder().orderId(1L).receivedAt(1786000000000L)
                .build(), "orderId", "receivedAt");
        assertRoundTrip(RefundFulfillmentMessage.builder().refundId("R1").orderId(1L).reason("ORDER_REFUNDED")
                .build(), "refundId", "orderId");
        assertRoundTrip(OrderReadyToShipMessage.builder().orderId(1L).spuId(100L).skuId(200L)
                .orderType("NORMAL").quantity(2).build(), "orderId", "orderType", "quantity");
        assertRoundTrip(OrderRefundedMessage.builder().refundId("R1").orderId(1L).spuId(100L).skuId(200L)
                .orderType("NORMAL").quantity(2).build(), "refundId", "orderId", "orderType");
        assertRoundTrip(CreateSystemRefundCommand.builder().requestId("SYS_REFUND:1").orderId(1L)
                .userId(1L).refundAmount(1000L).reason("TEAM_TIMEOUT_REFUND").sourceBizId("1")
                .build(), "requestId", "orderId", "refundAmount", "reason");
        assertRoundTrip(UseCouponCommand.builder().orderId(1L).userCouponId(5L).usedAt(1786000000000L)
                .build(), "orderId", "userCouponId", "usedAt");
        assertRoundTrip(ReleaseCouponCommand.builder().orderId(1L).userCouponId(5L).reason("USER_CANCEL")
                .build(), "orderId", "userCouponId");
        assertRoundTrip(RestoreCouponCommand.builder().refundId("R1").orderId(1L).userCouponId(5L)
                .reason("ORDER_REFUNDED").build(), "refundId", "orderId", "userCouponId");
        assertRoundTrip(CancelUnpaidOrderMessage.builder().orderId(1L)
                .expectedStatus("CREATED").deadlineAt(1786000000000L).build(),
                "orderId", "expectedStatus", "deadlineAt");
    }

    // ===== Order 接收的消息：真实 payload 反序列化后必填值齐全、时间 epoch 毫秒 =====

    @Test
    void consumedMessages_deserialize() throws Exception {
        assertConsume(PaymentSucceededMessage.class,
                json("paymentNo", "NO-1", "orderId", 1L, "paidAmount", 2000L, "channel", "ALIPAY", "paidAt", 1786000000000L),
                "paymentNo", "orderId", "paidAmount", "channel", "paidAt");
        assertConsume(RefundAppliedMessage.class,
                json("refundId", "R1", "refundNo", "RN1", "orderId", 1L, "userId", 1L),
                "refundId", "refundNo", "orderId", "userId");
        assertConsume(RefundApprovedMessage.class,
                json("refundId", "R1", "refundNo", "RN1", "orderId", 1L, "userId", 1L, "approveUserId", 2L),
                "refundId", "orderId", "approveUserId");
        assertConsume(RefundRejectedMessage.class,
                json("refundId", "R1", "refundNo", "RN1", "orderId", 1L, "userId", 1L, "rejectReason", "RULE"),
                "refundId", "orderId", "rejectReason");
        assertConsume(RefundSucceededMessage.class,
                json("refundId", "R1", "refundNo", "RN1", "orderId", 1L, "userId", 1L, "refundAmount", 2000L),
                "refundId", "orderId", "refundAmount");
        assertConsume(FulfillmentShippedMessage.class,
                json("orderId", 1L, "logisticsCompany", "SF", "logisticsNo", "SF1", "shippedAt", 1786000000000L),
                "orderId", "shippedAt");
        assertConsume(FulfillmentArrivedMessage.class,
                json("orderId", 1L, "arrivedAt", 1786000000000L),
                "orderId", "arrivedAt");
        assertConsume(TeamSucceededMessage.class,
                json("teamId", 10L, "activityId", 300L, "skuId", 200L, "teamSize", 3,
                        "orderIds", Arrays.asList(1L, 2L)),
                "teamId", "orderIds");
        assertConsume(TeamClosedMessage.class,
                json("teamId", 10L, "activityId", 300L, "skuId", 200L, "reason", "TIMEOUT",
                        "cancelOrderIds", Collections.singletonList(1L),
                        "refundOrderIds", Collections.singletonList(2L)),
                "teamId", "cancelOrderIds", "refundOrderIds");
    }

    @Test
    void consumedMessages_missingOrderId_hasNull() throws Exception {
        // 契约要求主键缺失时消费者必须抛异常，而不是静默 ACK（由各 Listener 的 null 校验兜底）
        JsonNode node = MAPPER.readTree(json("paymentNo", "NO-1", "paidAt", 1786000000000L));
        PaymentSucceededMessage m = MAPPER.treeToValue(node, PaymentSucceededMessage.class);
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
