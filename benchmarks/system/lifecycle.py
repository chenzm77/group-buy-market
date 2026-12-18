"""Payment channel simulation with ephemeral keys and real gateway + SDK verification."""

import base64
import datetime
import http.client
import json
import subprocess
import uuid
from urllib.parse import urlencode

from checks import G, I, O, expect, record
from client import call, order, parallel, ready, target
from lab import D, redis, sql, wait


def notify(no, amount):
    now = datetime.datetime.now(datetime.timezone(datetime.timedelta(hours=8)))
    params = dict(
        app_id="100000",
        seller_id="100000",
        out_trade_no=no,
        trade_no="lab" + no,
        total_amount=amount,
        trade_status="TRADE_SUCCESS",
        gmt_payment=now.strftime("%Y-%m-%d %H:%M:%S"),
    )
    message = "&".join(k + "=" + params[k] for k in sorted(params))
    raw = subprocess.check_output(
        ["openssl", "dgst", "-sha256", "-sign", str(D / "channel.pem")], input=message.encode()
    )
    params.update(sign_type="RSA2", sign=base64.b64encode(raw).decode())

    def send(_):
        c = http.client.HTTPConnection("127.0.0.1", target(), timeout=10)
        try:
            c.request(
                "POST",
                "/api/payments/alipay/notify",
                urlencode(params),
                {"Content-Type": "application/x-www-form-urlencoded"},
            )
            r = c.getresponse()
            return r.status, r.read().strip() == b"success"
        finally:
            c.close()

    result = parallel(3, send)
    expect(result == [(200, True)] * 3, "callbacks " + str(result))


F = "group_buy_market_fulfillment.t_fulfillment_order"
R = "group_buy_market_refund.t_refund_order"
PAY = "group_buy_market_payment.t_payment_order"


def post(path, user, **body):
    c, d, _ = call("/api/" + path, user, body)
    expect(c == 200, path + " " + str((c, d.get("code"), d.get("message"))))
    return d


def state(oid):
    return sql(f"""select o.status,coalesce(f.status,'-'),i.status,coalesce(p.status,'-'),coalesce(r.status,'-')
    from {O}t_order o left join {F} f on o.id=f.order_id left join {I}t_order_inventory i on o.id=i.order_id
    left join {PAY} p on o.id=p.order_id left join {R} r on o.id=r.order_id where o.id={oid}""").split()


def until(oid, *expected):
    def test():
        row = state(oid)
        return row if row[: len(expected)] == list(expected) else None

    try:
        return wait(str(expected), test, 85)
    except RuntimeError:
        print(oid, state(oid))
        raise


def pay(uid, oid, amount):
    d = post("payments/create", uid, orderId=oid)
    expect(d.get("payForm") and d.get("paymentNo"), "payment form")
    notify(d["paymentNo"], amount)


def create(uid, kind="normal", team=None):
    code, d = order(uid, "cycle-" + uuid.uuid4().hex, kind, 96 if kind == "group" else None, team)
    expect(code == 200, "create " + str(code))
    return d["orderId"]


def lifecycle():
    ready()
    redis(
        "SET",
        "session:labadmin",
        json.dumps(dict(userId=29998, sessionId="labadmin", role="ADMIN")),
        "EX",
        "300",
    )
    a = create(15000, "group")
    team = int(
        wait(
            "forming", lambda: sql(f"select team_id from {G}t_group_team_member where order_id={a}"), 25
        )
    )
    b = create(15001, "group", team)
    pay(15000, a, "89.00")
    until(a, "WAIT_GROUP")
    pay(15001, b, "89.00")
    for oid in (a, b):
        until(oid, "WAIT_SHIP", "WAIT_SHIP", "SOLD", "SUCCESS")
    record("group_paid", orders=[a, b], callbacks=6, team=team)
    ship = "admin/fulfillments/ship"
    body = dict(orderId=a, logisticsCompany="lab", logisticsNo="lab" + str(a))
    denied = call("/api/" + ship, 15000, body)[0]
    expect(denied == 403, "admin access")
    post(ship, "admin", **body)
    until(a, "SHIPPED", "SHIPPED")
    post("admin/fulfillments/arrive", "admin", orderId=a)
    until(a, "ARRIVED", "ARRIVED")
    post("fulfillments/receive", 15000, orderId=a)
    record("fulfillment", denied=denied, state=until(a, "RECEIVED", "RECEIVED", "SOLD"))
    c = create(15002)
    pay(15002, c, "99.00")
    until(c, "WAIT_SHIP", "WAIT_SHIP", "SOLD", "SUCCESS")
    post("refunds/apply", 15002, orderId=c, reason="test")
    record("refund", state=until(c, "CLOSED", "CANCELED", "REFUNDED", "REFUNDED", "SUCCESS"))
    d = create(15003)
    post("orders/cancel", 15003, orderId=d)
    record("order_cancel", state=until(d, "CANCELLED", "-", "RELEASED"))


if __name__ == "__main__":
    lifecycle()
