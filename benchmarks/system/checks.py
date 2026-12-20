import collections
import json
import os
import re
import sys
import time
import uuid
from pathlib import Path

from client import call, order, parallel, ready, run
from lab import redis, sql, wait

O = "group_buy_market_order."
I = "group_buy_market_inventory."
G = "group_buy_market_groupbuy."
M = "group_buy_market_marketing."
P = O + "t_order_create_process"
OUT = Path(os.environ["RESULTS"])
OUT.mkdir(exist_ok=True, parents=True)


def record(name, **kw):
    print(name, kw, flush=True)
    with (OUT / "checks.jsonl").open("a") as f:
        f.write(json.dumps(dict(name=name, **kw)) + "\n")


def expect(test, label):
    if not test:
        raise AssertionError(label)


def statuses(results):
    return dict(
        collections.Counter(
            str(code) + "/" + str(d.get("code", d.get("status", "-"))) for code, d in results
        )
    )


def branch(key):
    return sql(f"""SELECT p.order_id,p.status,ifnull(i.status,'-'),ifnull(m.status,'-'),ifnull(g.status,'-')
    FROM {P} p LEFT JOIN {I}t_order_inventory i USING(order_id)
    LEFT JOIN {M}t_order_coupon m USING(order_id) LEFT JOIN {G}t_group_order_reservation g USING(order_id)
    WHERE p.request_id='{key}'""").split()


def confirmed(key):
    row = branch(key)
    return (
        row if row[1:] == ["COMMITTED", "ORDER_CONFIRMED", "ORDER_CONFIRMED", "CONFIRMED"] else None
    )


def warmup():
    # HTTP readiness of Goods does not imply Order or the three MQ subscriptions are ready.
    code, d = order(18000, "ready-coupon")
    expect(code == 200, "warm order " + str((code, d.get("code"))))
    record(
        "ready",
        state=wait("Order and all three MQ confirmations", lambda: confirmed("ready-coupon"), 90),
    )
    for j in range(8):
        code, _ = order(18001 + j, "ready-" + str(j), "normal")
        expect(code == 200, "ordinary order warmup")


def auth():
    for i in range(2):
        sid, rid = "sid" + uuid.uuid4().hex, "rt" + uuid.uuid4().hex
        lid = uuid.uuid4().hex
        # Generate only the initial session locally. Rotation/revocation use the real RPCs.
        redis(
            "EVAL",
            """local sid,rid,id=unpack(ARGV)
            redis.call('setex','session:'..sid,1800,cjson.encode({sessionId=sid,userId=77,role='USER'}))
            redis.call('setex','auth:login:'..id,604800,cjson.encode({id=id,userId=77,role='USER',sessionId=sid,refreshTokenId=rid}))
            redis.call('setex','auth:login-credential:'..sid,1800,id)
            redis.call('setex','auth:login-credential:'..rid,604800,id)
            return 1""",
            "0",
            sid,
            rid,
            lid,
        )
        cookie = f"sessionId={sid}; refreshToken={rid}"

        def op(path):
            return call("/api/auth/" + path, body={}, cookie=cookie)

        results = parallel(16, lambda j: op("logout" if i and j == 0 else "refresh"))
        tokens = [
            pair[1]
            for code, d, cs in results
            if code == 200
            for pair in [c.split("=", 1) for c in cs]
            if pair[0] == "sessionId" and pair[1]
        ]
        if not i:
            record(
                "refresh", http=dict(collections.Counter(r[0] for r in results)), issued=len(tokens)
            )
            expect(
                sum(x[0] == 401 for x in results) == 15
                and len(tokens) == 1
                and redis("EXISTS", "session:" + tokens[0]) == "1",
                "single rotation",
            )
            expect(op("logout")[0] == 200, "logout via old credentials")
        keys = ["auth:login:" + lid, "session:" + sid] + ["session:" + t for t in tokens]
        remain = redis("EXISTS", *keys)
        record(
            "logout_race" if i else "logout_old",
            sessions_left=int(remain),
            issued=len(tokens),
            http=dict(collections.Counter(r[0] for r in results)),
        )
        expect(remain == "0" and len(tokens) <= 1, "logout race")
    redis("SET", "auth:banned-user:29001", "1", "EX", "60")
    try:
        before = call("/api/users/profile", 29001)[0]
        public = call("/api/goods/detail?spuId=2", 29001)
    finally:
        redis("DEL", "auth:banned-user:29001")
    after = call("/api/users/profile", 29001)[0]
    record(
        "ban",
        blocked=before,
        restored=after,
        anonymous=public[0],
        coupons=len(public[1].get("availableCoupons") or []),
    )
    expect(
        before == 403 and after == 200 and public[0] == 200 and not public[1].get("availableCoupons"),
        "ban",
    )


def races():
    key = "race-" + uuid.uuid4().hex[:8]
    expect(
        sql(f"select available_stock from {I}t_sku_stock where sku_id=602") == "50", "reset rush SKU"
    )
    data = run(16, lambda i: order(11000 + i, key + "r" + str(i), "rush", 301), count=300)
    res = [s[1:3] for s in data[1]]
    stock = sql(f"select available_stock,locked_stock from {I}t_sku_stock where sku_id=602").split()
    record("rush", http=statuses(res), available=int(stock[0]), locked=int(stock[1]))
    expect(
        stock == ["0", "50"]
        and sum(code == 200 for code, _ in res) == 50
        and sum(code == 409 for code, _ in res) == 250,
        "rush responses or stock totals differ, inspect checks.jsonl",
    )
    results = parallel(3, lambda _: order(12001, key + "d"))
    rows = wait("duplicate", lambda: confirmed(key + "d"), 45)
    count = int(sql(f"select count(*) from {O}t_order where request_id='{key}d'"))
    record("duplicate", responses=statuses(results), orders=count, branches=rows)
    expect(count == 1 and any(c == 200 for c, d in results), "duplicate")
    # Two different requests for one account compete for the same coupon.
    res = parallel(2, lambda j: order(12002, key + "c" + str(j)))
    record("coupon", responses=statuses(res))
    expect(sorted(c for c, d in res) == [200, 409], "coupon competition")
    code, d = order(12100, key + "open", "group", 1)
    expect(code == 200, "open team")
    team = int(
        wait(
            "forming",
            lambda: sql(
                f"select id from {G}t_group_team where leader_user_id=12100 and status='FORMING'"
            ),
            45,
        )
    )
    res = parallel(24, lambda i: order(12200 + i, key + "j" + str(i), "group", 1, team))
    locked = int(sql(f"select locked_count from {G}t_group_team where id={team}"))
    record("team", responses=statuses(res), locked=locked)
    expect(
        sum(c == 200 for c, d in res) == 1 and sum(c == 409 for c, d in res) == 23 and locked == 2,
        "last seat",
    )


def audit(prefix, committed, aborted=0, timeout=50):
    # Empty or missing workflows cannot be detected by checking only existing rows.
    expected_totals = {"COMMITTED": committed, "ABORTED": aborted}
    if not re.fullmatch("[a-z0-9-]+", prefix):
        raise ValueError(prefix)
    query = f"""SELECT p.status,COALESCE(i.status,'-'),COALESCE(m.status,'-'),COALESCE(g.status,'-'),
    p.user_coupon_id IS NOT NULL,p.order_type='GROUP_BUY',count(*),
    count(o.id),sum(if(o.id is not null AND (o.user_id<>p.user_id OR o.payable_amount<>p.payable_amount),1,0))
    FROM {P} p LEFT JOIN {I}t_order_inventory i USING(order_id)
    LEFT JOIN {M}t_order_coupon m USING(order_id) LEFT JOIN {G}t_group_order_reservation g USING(order_id)
    LEFT JOIN {O}t_order o ON o.id=p.order_id WHERE p.request_id LIKE '{prefix}%' GROUP BY 1,2,3,4,5,6"""
    end = time.monotonic() + timeout
    while True:
        bad = 0
        groups = [line.split() for line in sql(query).splitlines()]
        totals = collections.Counter()
        for state, inv, coupon, team, has, group, n, orders, wrong in groups:
            totals[state] += int(n)
            commit = state == "COMMITTED"
            expected = "ORDER_CONFIRMED" if commit else "CREATION_CANCELLED"
            if not (
                state in ("COMMITTED", "ABORTED")
                and inv == expected
                and coupon == (expected if has == "1" else "-")
                and team == (("CONFIRMED" if commit else "CANCELLED") if group == "1" else "-")
                and int(orders) == int(n) * commit
                and not int(wrong)
            ):
                bad += int(n)
        complete = all(totals[k] == v for k, v in expected_totals.items())
        if (complete and not bad) or time.monotonic() >= end:
            break
        time.sleep(1)
    counts = sql(f"""SELECT (select count(*) from {I}t_sku_stock where available_stock<0 or locked_stock<0 or total_stock<>available_stock+locked_stock+sold_stock+unavailable_stock),
    (select count(*) from {I}t_activity_quota where available_quota<0 or locked_quota<0 or total_quota<>available_quota+locked_quota+used_quota),
    (select count(*) from {G}t_group_team where locked_count>target_count or locked_count<paid_count),
    (select count(*) from {O}mq_outbox where status='PENDING')""").split()
    record(
        "audit-" + prefix,
        groups=groups,
        expected=expected_totals,
        actual=dict(totals),
        wrong=bad,
        stock=int(counts[0]),
        quota=int(counts[1]),
        team=int(counts[2]),
        pending=int(counts[3]),
    )
    expect(complete and not bad and counts[:3] == ["0"] * 3, "cross-service audit")


if __name__ == "__main__":
    ready()
    for test in sys.argv[1:]:
        if test in ["auth", "races", "warmup"]:
            globals()[test]()
        elif test == "race-":
            # The losing coupon request can fail during preview before it has a workflow.
            # Require all 250 inventory and 23 seat rejects, and exactly one coupon winner.
            attempts, winners = map(
                int,
                sql(
                    f"SELECT count(*),coalesce(sum(status='COMMITTED'),0) FROM {P} "
                    "WHERE request_id LIKE 'race-%' AND user_coupon_id=12002"
                ).split(),
            )
            expect(attempts in (1, 2) and winners == 1, "coupon race workflows")
            audit(test, 50 + 1 + 1 + 2, 250 + 23 + (attempts - 1))
        elif test == "perf-":
            audit(test, 2 * 36 + 12 * 120)
        else:
            raise ValueError(test)
