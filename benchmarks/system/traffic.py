import collections
import concurrent.futures as cf
import hashlib
import http.client
import json
import time

from checks import expect, record
from client import describe, ready, run, target
from lab import wait
from seed import fetch, publish


def version(uid):
    c = http.client.HTTPConnection("127.0.0.1", target(), timeout=8)
    try:
        c.request(
            "GET", f"/api/goods/detail?spuId={uid % 100 + 1}", headers={"Cookie": f"sessionId=lab{uid}"}
        )
        res = c.getresponse()
        data = json.loads(res.read())
        if res.status != 200 or data.get("spuId") != uid % 100 + 1:
            return f"error-{res.status}-{data.get('code', 'unexpected')}"
        return res.getheader("X-Lab-Version", "base")
    finally:
        c.close()


def exercise():
    ready()
    # Route selection is evaluated separately from cold-cache capacity.
    with cf.ThreadPoolExecutor(4) as pool:
        warm = collections.Counter(pool.map(version, range(20001, 20101)))
    record("route_warmup", responses=dict(warm))
    cat = "group-buy-market-gateway-catalog.json"
    rules = "group-buy-market-gateway-traffic.json"
    name = "group-buy-market-goods"
    name2 = name + "-gateway-api-1.0.1.json"
    second = json.loads(fetch(name + "-gateway-api-1.0.0.json"))
    second["serviceVersion"] = "1.0.1"
    (route,) = [x for x in second["routes"] if x["path"] == "/api/goods/detail"]
    route["behavior"]["response"].append(
        dict(name="set-response-headers.v1", config={"set": {"X-Lab-Version": "shadow"}})
    )
    basecat = fetch(cat)
    full = json.loads(basecat)
    full["dataIds"].append(name2)
    old = fetch(rules)
    policy = json.loads(old)
    try:
        publish(name2, json.dumps(second))
        publish(cat, json.dumps(full))
        policy["services"][name] = dict(
            defaultVersion="1.0.0", canary=dict(version="1.0.1", userIds=["20001"], percentage=20)
        )
        publish(rules, json.dumps(policy))
        wait("canary", lambda: version(20001) == "shadow", 35)

        def test(uid):
            bucket = (
                int.from_bytes(hashlib.sha256((name + chr(0) + str(uid)).encode()).digest()[:8], "big")
                % 10000
            )
            expected = "shadow" if uid == 20001 or bucket < 2000 else "base"
            return expected, version(uid), version(uid)

        with cf.ThreadPoolExecutor(8) as pool:
            rows = list(pool.map(test, range(20001, 20501)))
        wrong = sum(not (x == y == z) for x, y, z in rows)
        record(
            "canary",
            invalid=sum(any(v.startswith("error-") for v in row) for row in rows),
            errors=dict(collections.Counter(v for row in rows for v in row if v.startswith("error-"))),
            users=len(rows),
            selected=sum(y == "shadow" for x, y, z in rows),
            wrong=wrong,
        )
        expect(not wrong, "missing response or incorrect canary target")
        control = next(i for i, row in enumerate(rows, 20001) if row[0] == "base")
        policy["services"][name] = dict(defaultVersion="1.0.1")
        with cf.ThreadPoolExecutor(1) as pool:
            future = pool.submit(
                run,
                6,
                lambda i: (200, "ok") if version(control) in ("shadow", "base") else (0, "invalid"),
                5,
            )
            time.sleep(0.4)
            publish(rules, json.dumps(policy))
            wait("switch", lambda: version(control) == "shadow", 18)
            policy["services"][name] = dict(defaultVersion="9.9.9")
            publish(rules, json.dumps(policy))
            time.sleep(2)
            kept = version(control) == "shadow"
            publish(rules, old)
            wait("rollback", lambda: version(20001) == "base", 25)
            stats = describe(future.result())
            record("switch", control=control, kept=kept, **stats)
            expect(kept and stats["n"] == stats["ok"], "route updates")
    finally:
        publish(rules, old)
        publish(cat, basecat)


if __name__ == "__main__":
    exercise()
