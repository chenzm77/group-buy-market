"""Interrupt only the disposable Order and RocketMQ containers."""

import concurrent.futures as cf
import sys
import time
import uuid

from checks import O, P, audit, branch, confirmed, expect, record
from client import call, order, ready
from lab import dc, sql, wait


def held(key):
    row = branch(key)
    return row if row[1:] == ["TRYING", "RESERVED", "RESERVED", "TRIED"] else None


def changes(key):
    return sql(
        f"select order_id,sha2(owner_token,256),sha2(price_snapshot_json,256),lease_until,decision_deadline from {P} where request_id='{key}'"
    ).split()


def crash():
    prefix = "fault-" + uuid.uuid4().hex[:8]
    keys = [prefix + "take", prefix + "orphan"]
    # Use a single running coordinator until both attempts are held before commit.
    expect("order2" not in dc("ps", "--services", "--status", "running").split(), "reset before crash")
    dc("exec", "-T", "order", "touch", "/tmp/bench-hold")
    start = time.monotonic()
    try:
        with cf.ThreadPoolExecutor(2) as pool:
            fs = [pool.submit(order, 13000 + i, k) for i, k in enumerate(keys)]
            states = [wait("all three Try", lambda: held(k), 7) for k in keys]
            before = changes(keys[0])
            record("before_crash", keys=keys, states=states, deadline=int(before[4]) - int(before[3]))
            dc("kill", "-s", "SIGKILL", "order")
            killed = time.monotonic()
            dc("up", "-d", "order2")
            initial = [f.result()[0] for f in fs]
            attempts = []

            def resume():
                code, d = order(13000, keys[0])
                attempts.append([code, d.get("code", "-")])
                return d.get("orderId") if code == 200 else None

            # Wait for the replacement instance to be reachable without exhausting the user rate limit.
            wait(
                "Order replacement",
                lambda: call("/api/orders/list?pageNo=1&pageSize=5", 13000)[0] in (200, 400, 409),
                45,
            )
            oid = wait("takeover", resume, 32)
            after = changes(keys[0])
            row = wait("confirmed", lambda: confirmed(keys[0]), 40)
            record(
                "takeover",
                initial=initial,
                attempts=attempts,
                seconds=round(time.monotonic() - killed, 3),
                state=row,
                same_order=before[0] == str(oid) == after[0],
                new_owner=before[1] != after[1],
                same_price=before[2] == after[2],
            )
            expect(
                before[0] == str(oid) == after[0] and before[1] != after[1] and before[2] == after[2],
                "resume",
            )
    finally:
        dc("up", "-d", "order")
        dc("exec", "-T", "order", "rm", "-f", "/tmp/bench-hold")

    def cancelled():
        z = branch(keys[1])
        return (
            z if z[1:] == ["ABORTED", "CREATION_CANCELLED", "CREATION_CANCELLED", "CANCELLED"] else None
        )

    row = wait("automatic recovery", cancelled, 115)
    record("orphan", state=row, seconds=round(time.monotonic() - start, 3))
    audit(prefix, 1, 1)
    dc("stop", "-t", "3", "order2")


def outage():
    key = "outage-" + uuid.uuid4().hex[:8]

    def pending():
        return sql(
            f"SELECT status,retry_count FROM {O}mq_outbox WHERE tag='OrderCreationCommitted' and JSON_UNQUOTE(JSON_EXTRACT(payload_json,'$.orderId'))='{oid}'"
        ).split()

    try:
        dc("stop", "-t", "3", "broker")
        code, d = order(13002, key)
        expect(code == 200, "order during outage: " + str(d.get("code")))
        oid = d["orderId"]

        def failed():
            r = pending()
            return r if r and r[0] == "PENDING" and int(r[1]) > 0 else None

        row = wait("outbox retry", failed, 25)
        record("broker_offline", response=code, outbox=row, state=branch(key))
    finally:
        start = time.monotonic()
        dc("start", "broker")
    final = wait("outbox delivered", lambda: confirmed(key), 140)
    row = pending()
    record("broker_recovered", outbox=row, state=final, seconds=round(time.monotonic() - start, 3))
    expect(row[0] == "SENT", "outbox")


if __name__ == "__main__":
    ready()
    for test in sys.argv[1:]:
        {"crash": crash, "outage": outage}[test]()
