"""Loopback-only HTTP client. Check the application response, not just HTTP 200."""

import collections
import concurrent.futures as cf
import http.client
import json
import math
import threading
import time
from functools import lru_cache
from urllib.parse import urlsplit

from lab import port, wait

local = threading.local()


@lru_cache()
def target():
    return urlsplit(port("gateway", 8080)).port


def call(path, uid=None, body=None, cookie=None):
    c = getattr(local, "client", None)
    if c is None:
        local.client = c = http.client.HTTPConnection("127.0.0.1", target(), timeout=14)
    headers = {"Content-Type": "application/json"}
    if uid is not None:
        headers["Cookie"] = "sessionId=lab" + str(uid)
    if cookie:
        headers["Cookie"] = cookie
    try:
        c.request(
            "GET" if body is None else "POST", path, None if body is None else json.dumps(body), headers
        )
        r = c.getresponse()
        raw = r.read()
        try:
            data = json.loads(raw) if raw else {}
        except ValueError:
            data = {"code": "malformed"}
        if not isinstance(data, dict):
            data = {"code": "unexpected"}
        return r.status, data, [v.split(";")[0] for k, v in r.getheaders() if k.lower() == "set-cookie"]
    except (http.client.HTTPException, OSError) as e:
        c.close()
        return 0, {"code": type(e).__name__}, []


def order(uid, key, kind="coupon", spu=None, team=None):
    group = kind not in ("normal", "rush")
    spu = spu or uid % 100 + (1 if group else 101)
    body = dict(
        requestId=key,
        addressId=uid,
        spuId=spu,
        items=[dict(skuId=2 * spu, quantity=1)],
        orderType="GROUP_BUY" if group else "NORMAL",
    )
    if group:
        body.update(activityId=spu, groupAction="JOIN_TEAM" if team else "OPEN_TEAM")
        if team:
            body["teamId"] = team
    if kind == "coupon":
        body["userCouponId"] = uid
    return call("/api/orders/create", uid, body)[:2]


def detail(uid):
    spu = uid % 100 + 1
    code, d, _ = call("/api/goods/detail?spuId=" + str(spu), uid)
    ok = (
        code == 200
        and d.get("spuId") == spu
        and len(d.get("skus") or []) == 2
        and (d.get("activity") or {}).get("activityId") == spu
        and (d.get("activityStats") or {}).get("activityId") == spu
        and all(
            d.get(k) is True
            for k in ["groupbuyStatsAvailable", "inventoryAvailable", "couponInfoAvailable"]
        )
        and any(x.get("userCouponId") == uid for x in d.get("availableCoupons") or [])
    )
    if ok:
        return code, "ok"
    missing = [
        k
        for k in ("inventoryAvailable", "groupbuyStatsAvailable", "couponInfoAvailable")
        if not d.get(k)
    ]
    if not any(x.get("userCouponId") == uid for x in d.get("availableCoupons") or []):
        missing.append("personalCoupon")
    return code, str(d.get("code", "+".join(missing) or "partial"))


def purchase(uid, key, kind):
    code, d = order(uid, key, kind)
    ok = code == 200 and d.get("orderId") and d.get("requestId") == key and d.get("status") == "CREATED"
    return code, "ok" if ok else str(d.get("code", "invalid"))


def parallel(n, fn):
    gate = threading.Barrier(n, timeout=15)

    def start(i):
        gate.wait()
        return fn(i)

    with cf.ThreadPoolExecutor(n) as pool:
        return list(pool.map(start, range(n)))


def ready():
    target()
    return wait("complete authenticated product detail", lambda: detail(29999) == (200, "ok"), 90)


def run(n, fn, seconds=0, count=0):
    target()
    start = []
    gate = threading.Barrier(n, action=lambda: start.append(time.monotonic()), timeout=12)

    def worker(i):
        samples = []
        gate.wait()
        while i < count if count else time.monotonic() - start[0] < seconds:
            t = time.monotonic()
            code, result = fn(i)
            samples.append((i, code, result, round((time.monotonic() - t) * 1000, 4)))
            i += n
        return samples

    with cf.ThreadPoolExecutor(n) as pool:
        parts = list(pool.map(worker, range(n)))
        elapsed = time.monotonic() - start[0]
    return elapsed, [s for part in parts for s in part]


def describe(data):
    elapsed, samples = data
    lat = sorted(s[3] for s in samples)
    pct = lambda x: lat[math.ceil(len(lat) * x) - 1]
    counts = collections.Counter(str(s[1]) + "/" + s[2] for s in samples)
    ok = counts["200/ok"]
    return dict(
        n=len(lat),
        ok=ok,
        seconds=round(elapsed, 4),
        success_s=round(ok / elapsed, 2),
        p50=pct(0.5),
        p95=pct(0.95),
        p99=pct(0.99),
        maximum=lat[-1],
        results=dict(counts),
    )


if __name__ == "__main__":
    print("goods", detail(29999))
    print("order", order(1, "probeone"))
