# -*- coding: utf-8 -*-
"""
group-buy-market v2.1 MQ 契约生成器。

根据 13 Topic / 33 messageType 注册表生成：
  - contracts/mq/asyncapi.yaml
  - contracts/mq/schema/common/message-envelope-v1.json
  - contracts/mq/schema/{owner}/{Type}-v1.json      （payload Schema）
  - contracts/mq/examples/{Type}-v1.json            （合法样例：完整信封 + payload）
  - contracts/mq/examples/invalid/{Type}-missing-required.json （必填字段缺失非法样例）

运行：python contracts/mq/generate.py
重复运行幂等（覆盖生成）。
"""
import json
import os
import re

HERE = os.path.dirname(os.path.abspath(__file__))
SCHEMA_DIR = os.path.join(HERE, "schema")
EXAMPLES_DIR = os.path.join(HERE, "examples")
INVALID_DIR = os.path.join(EXAMPLES_DIR, "invalid")

# ---------------------------------------------------------------- 注册表
# type, kind(event|command), topic, producer(source), fields[(name,jsonType,optional)]
def F(name, jt, opt=False):
    return (name, jt, opt)

MESSAGES = [
    # ---- events ----
    dict(type="ProductChanged", kind="event", topic="goods.event.topic", producer="goods", fields=[
        F("spuId", "integer"), F("changeType", "string")]),
    dict(type="ProductSalesChanged", kind="event", topic="goods.event.topic", producer="goods", fields=[
        F("spuId", "integer"), F("effectiveSaleQuantity", "integer"),
        F("refundedQuantity", "integer"), F("netSaleQuantity", "integer"),
        F("projectionVersion", "integer")]),
    dict(type="OrderReadyToShip", kind="event", topic="order.event.topic", producer="order", fields=[
        F("orderId", "integer"), F("spuId", "integer"), F("skuId", "integer"),
        F("activityId", "integer", True), F("orderType", "string"), F("quantity", "integer")]),
    dict(type="OrderRefunded", kind="event", topic="order.event.topic", producer="order", fields=[
        F("refundId", "string"), F("orderId", "integer"), F("spuId", "integer"), F("skuId", "integer"),
        F("activityId", "integer", True), F("orderType", "string"), F("quantity", "integer")]),
    dict(type="PaymentSucceeded", kind="event", topic="payment.event.topic", producer="payment", fields=[
        F("paymentNo", "string"), F("orderId", "integer"), F("paidAmount", "integer"),
        F("channel", "string"), F("paidAt", "integer")]),
    dict(type="PaymentRefunded", kind="event", topic="payment.event.topic", producer="payment", fields=[
        F("refundNo", "string"), F("orderId", "integer"), F("paymentNo", "string"),
        F("refundAmount", "integer"), F("refundedAt", "integer")]),
    dict(type="RefundApplied", kind="event", topic="refund.event.topic", producer="refund", fields=[
        F("refundId", "string"), F("refundNo", "string"), F("orderId", "integer"), F("userId", "integer")]),
    dict(type="RefundApproved", kind="event", topic="refund.event.topic", producer="refund", fields=[
        F("refundId", "string"), F("refundNo", "string"), F("orderId", "integer"),
        F("userId", "integer"), F("approveUserId", "integer")]),
    dict(type="RefundRejected", kind="event", topic="refund.event.topic", producer="refund", fields=[
        F("refundId", "string"), F("refundNo", "string"), F("orderId", "integer"),
        F("userId", "integer"), F("rejectReason", "string")]),
    dict(type="RefundSucceeded", kind="event", topic="refund.event.topic", producer="refund", fields=[
        F("refundId", "string"), F("refundNo", "string"), F("orderId", "integer"),
        F("userId", "integer"), F("refundAmount", "integer")]),
    dict(type="TeamOpened", kind="event", topic="groupbuy.event.topic", producer="groupbuy", fields=[
        F("teamId", "integer"), F("activityId", "integer"), F("skuId", "integer"),
        F("leaderUserId", "integer"), F("targetCount", "integer"), F("lockedCount", "integer"),
        F("expireAt", "integer")]),
    dict(type="TeamJoined", kind="event", topic="groupbuy.event.topic", producer="groupbuy", fields=[
        F("teamId", "integer"), F("teamMemberId", "integer"), F("activityId", "integer"),
        F("skuId", "integer"), F("userId", "integer"), F("lockedCount", "integer"),
        F("remainingSlots", "integer")]),
    dict(type="TeamMemberReleased", kind="event", topic="groupbuy.event.topic", producer="groupbuy", fields=[
        F("teamId", "integer"), F("teamMemberId", "integer"), F("activityId", "integer"),
        F("skuId", "integer"), F("userId", "integer"), F("previousStatus", "string"),
        F("remainingSlots", "integer"), F("reason", "string")]),
    dict(type="TeamSucceeded", kind="event", topic="groupbuy.event.topic", producer="groupbuy", fields=[
        F("teamId", "integer"), F("activityId", "integer"), F("skuId", "integer"),
        F("teamSize", "integer"), F("orderIds", "array-integer")]),
    dict(type="TeamClosed", kind="event", topic="groupbuy.event.topic", producer="groupbuy", fields=[
        F("teamId", "integer"), F("activityId", "integer"), F("skuId", "integer"),
        F("reason", "string"), F("cancelOrderIds", "array-integer"), F("refundOrderIds", "array-integer")]),
    dict(type="FulfillmentShipped", kind="event", topic="fulfillment.event.topic", producer="fulfillment", fields=[
        F("orderId", "integer"), F("logisticsCompany", "string"), F("logisticsNo", "string"),
        F("shippedAt", "integer")]),
    dict(type="FulfillmentArrived", kind="event", topic="fulfillment.event.topic", producer="fulfillment", fields=[
        F("orderId", "integer"), F("arrivedAt", "integer")]),
    # ---- commands ----
    dict(type="ConfirmInventory", kind="command", topic="inventory.command.topic", producer="order", fields=[
        F("orderId", "integer"), F("skuId", "integer"), F("activityId", "integer", True),
        F("quantity", "integer")]),
    dict(type="ReleaseInventory", kind="command", topic="inventory.command.topic", producer="order", fields=[
        F("orderId", "integer"), F("skuId", "integer"), F("activityId", "integer", True),
        F("quantity", "integer"), F("reason", "string")]),
    dict(type="RefundInventory", kind="command", topic="inventory.command.topic", producer="order", fields=[
        F("refundId", "string"), F("orderId", "integer"), F("skuId", "integer"),
        F("activityId", "integer", True), F("quantity", "integer")]),
    dict(type="MarkGroupMemberPaid", kind="command", topic="groupbuy.command.topic", producer="order", fields=[
        F("orderId", "integer"), F("teamId", "integer"), F("teamMemberId", "integer"),
        F("paidAt", "integer")]),
    dict(type="CancelGroupMember", kind="command", topic="groupbuy.command.topic", producer="order", fields=[
        F("orderId", "integer"), F("teamId", "integer"), F("teamMemberId", "integer"),
        F("reason", "string")]),
    dict(type="RefundGroupMember", kind="command", topic="groupbuy.command.topic", producer="order", fields=[
        F("refundId", "string"), F("orderId", "integer"), F("teamId", "integer"),
        F("teamMemberId", "integer"), F("reason", "string")]),
    dict(type="CloseExpiredTeam", kind="command", topic="groupbuy.command.topic", producer="groupbuy", fields=[
        F("teamId", "integer"), F("expectedExpireAt", "integer")]),
    dict(type="CreateFulfillment", kind="command", topic="fulfillment.command.topic", producer="order", fields=[
        F("orderId", "integer")]),
    dict(type="ReceiveFulfillment", kind="command", topic="fulfillment.command.topic", producer="order", fields=[
        F("orderId", "integer"), F("receivedAt", "integer")]),
    dict(type="RefundFulfillment", kind="command", topic="fulfillment.command.topic", producer="order", fields=[
        F("refundId", "string"), F("orderId", "integer"), F("reason", "string")]),
    dict(type="RefundPayment", kind="command", topic="payment.command.topic", producer="refund", fields=[
        F("refundNo", "string"), F("orderId", "integer"), F("refundAmount", "integer"),
        F("refundReason", "string")]),
    dict(type="CreateSystemRefund", kind="command", topic="refund.command.topic", producer="order", fields=[
        F("requestId", "string"), F("orderId", "integer"), F("userId", "integer"),
        F("refundAmount", "integer"), F("reason", "string"), F("sourceBizId", "string")]),
    dict(type="UseCoupon", kind="command", topic="marketing.command.topic", producer="order", fields=[
        F("orderId", "integer"), F("userCouponId", "integer"), F("usedAt", "integer")]),
    dict(type="ReleaseCoupon", kind="command", topic="marketing.command.topic", producer="order", fields=[
        F("orderId", "integer"), F("userCouponId", "integer"), F("reason", "string")]),
    dict(type="RestoreCoupon", kind="command", topic="marketing.command.topic", producer="order", fields=[
        F("refundId", "string"), F("orderId", "integer"), F("userCouponId", "integer"),
        F("reason", "string")]),
    dict(type="CancelUnpaidOrder", kind="command", topic="order.delay.command.topic", producer="order", fields=[
        F("orderId", "integer"), F("expectedStatus", "string"), F("deadlineAt", "integer")]),
]

BY_TYPE = {m["type"]: m for m in MESSAGES}


def js_type(jt):
    if jt == "array-integer":
        return {"type": "array", "items": {"type": "integer"}}
    return {"type": jt}


# ---------------------------------------------------------------- envelope
ENVELOPE_SCHEMA = {
    "$schema": "http://json-schema.org/draft-07/schema#",
    "$id": "contracts/mq/schema/common/message-envelope-v1.json",
    "title": "MessageEnvelope",
    "description": "v2.1 MQ 统一信封。金额单位分；时间 Unix epoch 毫秒；messageType 与 Tag 完全一致。",
    "type": "object",
    "required": ["messageId", "messageType", "schemaVersion", "source", "traceId", "businessKey", "payload"],
    "properties": {
        "messageId": {"type": "string", "description": "全局唯一；重试同一个逻辑消息必须复用原 messageId"},
        "messageType": {"type": "string", "description": "不带 Event/Command 后缀，与 Tag 一致"},
        "schemaVersion": {"type": "integer", "minimum": 1},
        "source": {"type": "string", "description": "服务短名 order/payment/refund/groupbuy/inventory/fulfillment/goods/search/marketing"},
        "occurredAt": {"type": ["integer", "null"], "description": "Event 必填（epoch 毫秒）"},
        "requestedAt": {"type": ["integer", "null"], "description": "Command 必填（epoch 毫秒）"},
        "traceId": {"type": "string"},
        "businessKey": {"type": "string", "description": "日志/顺序键；不替代 messageId 幂等"},
        "payload": {"type": "object", "description": "见各 messageType 的 payload Schema"},
    },
}


def payload_schema(m):
    required = [n for (n, jt, opt) in m["fields"] if not opt]
    props = {n: js_type(jt) for (n, jt, opt) in m["fields"]}
    owner = m["topic"].split(".")[0]
    return {
        "$schema": "http://json-schema.org/draft-07/schema#",
        "$id": "contracts/mq/schema/{}/{}-v1.json".format(owner, m["type"]),
        "title": m["type"],
        "description": "{} ({} {} schemaVersion=1)".format(m["type"], "Event" if m["kind"] == "event" else "Command", owner),
        "type": "object",
        "required": required,
        "properties": props,
    }


# ---------------------------------------------------------------- example values
def sample_value(name, jt):
    if jt == "integer":
        if name in ("paidAt", "refundedAt", "shippedAt", "arrivedAt", "usedAt", "expireAt",
                    "expectedExpireAt", "deadlineAt", "paidAt"):
            return 1786000000000
        if name.endswith("Time") or name.endswith("At"):
            return 1786000000000
        return 10001 if name == "orderId" else 20001
    if jt == "string":
        if name.endswith("No") or name == "requestId" or name == "refundNo" or name == "paymentNo":
            return "NO-20260807-0001"
        if name == "sourceBizId":
            return "ORDER:10001"
        if name in ("orderType",):
            return "NORMAL"
        if name in ("expectedStatus",):
            return "CREATED"
        if name in ("previousStatus",):
            return "PENDING_ORDER"
        if name in ("channel",):
            return "ALIPAY"
        if name == "changeType":
            return "SPU_UPDATED"
        if name == "reason":
            return "EXAMPLE"
        if name == "rejectReason":
            return "REJECTED_BY_RULE"
        if name == "refundReason":
            return "USER_REQUEST"
        if name == "logisticsCompany":
            return "SF"
        if name == "logisticsNo":
            return "SF1234567890"
        if name == "messageId":
            return "01JEXAMPLEMESSAGEID000000000000000"
        if name == "traceId":
            return "trace-00000001"
        return "EXAMPLE-VALUE"
    if jt == "array-integer":
        return [10001, 10002]
    return None


def sample_payload(m):
    return {n: sample_value(n, jt) for (n, jt, opt) in m["fields"]}


def sample_envelope(m):
    ts = 1786000000000
    env = {
        "messageId": "01JEXAMPLEMESSAGEID000000000000000",
        "messageType": m["type"],
        "schemaVersion": 1,
        "source": m["producer"],
        "occurredAt": ts if m["kind"] == "event" else None,
        "requestedAt": None if m["kind"] == "event" else ts,
        "traceId": "trace-00000001",
        "businessKey": "{}:{}".format(m["type"], 10001),
        "payload": sample_payload(m),
    }
    return env


def missing_required_example(m):
    """去掉第一个必填字段，构造非法样例"""
    required = [n for (n, jt, opt) in m["fields"] if not opt]
    if not required:
        return None
    dropped = required[0]
    env = sample_envelope(m)
    env["payload"].pop(dropped, None)
    env["messageId"] = "01JINVALIDMESSAGEID0000000000000000"
    return env, dropped


def write_json(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        json.dump(obj, f, ensure_ascii=False, indent=2)
        f.write("\n")


# ---------------------------------------------------------------- asyncapi.yaml
def asyncapi_yaml():
    lines = []
    lines.append("asyncapi: '2.6.0'")
    lines.append("info:")
    lines.append("  title: group-buy-market MQ contract")
    lines.append("  version: '1.0.0'")
    lines.append("  description: >-")
    lines.append("    v2.1 目标态 13 Topic / 33 messageType。Schema 强契约 + Java 弱耦合；")
    lines.append("    messageType 与 Tag 完全一致；金额分；时间 epoch 毫秒。")
    lines.append("channels:")
    # group messages by topic
    topics = {}
    for m in MESSAGES:
        topics.setdefault(m["topic"], []).append(m)
    for topic in sorted(topics):
        tname = topic.replace(".", "_")
        lines.append("  {}:".format(tname))
        lines.append("    publish:")
        lines.append("      summary: \"{}\"".format(topic))
        lines.append("      message:")
        lines.append("        oneOf:")
        for m in topics[topic]:
            lines.append("          - name: {}".format(m["type"]))
            lines.append("            title: {} ({})".format(m["type"], m["kind"]))
            lines.append("            messageId: {}".format(m["type"]))
            lines.append("            contentType: application/json")
            lines.append("            schemaFormat: application/vnd.aai.asyncapi;version=2.6.0")
            owner = m["topic"].split(".")[0]
            lines.append("            payload:")
            lines.append("              $ref: '#/components/schemas/{}'".format(m["type"]))
            lines.append("              x-tag: {}".format(m["type"]))
    lines.append("components:")
    lines.append("  schemas:")
    for m in sorted(MESSAGES, key=lambda x: x["type"]):
        owner = m["topic"].split(".")[0]
        lines.append("    {}:".format(m["type"]))
        lines.append("      $ref: \"schema/{}/{}-v1.json\"".format(owner, m["type"]))
    return "\n".join(lines) + "\n"


def main():
    write_json(os.path.join(SCHEMA_DIR, "common", "message-envelope-v1.json"), ENVELOPE_SCHEMA)
    for m in MESSAGES:
        owner = m["topic"].split(".")[0]
        write_json(os.path.join(SCHEMA_DIR, owner, "{}-v1.json".format(m["type"])), payload_schema(m))
        write_json(os.path.join(EXAMPLES_DIR, "{}-v1.json".format(m["type"])), sample_envelope(m))
        bad = missing_required_example(m)
        if bad:
            write_json(os.path.join(INVALID_DIR, "{}-missing-required.json".format(m["type"])), bad[0])
    with open(os.path.join(HERE, "asyncapi.yaml"), "w", encoding="utf-8") as f:
        f.write(asyncapi_yaml())
    print("generated {} message schemas + examples under contracts/mq/".format(len(MESSAGES)))


if __name__ == "__main__":
    main()
