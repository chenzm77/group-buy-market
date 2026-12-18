"""Use the gateway to race a refund request against shipping the same order."""

import concurrent.futures as cf
import json
import time

from checks import I, O, expect, record
from client import call, parallel, ready
from lab import redis, sql
from lifecycle import PAY, F, R, create, pay, until


def exercise():
    ready()
    redis(
        "SET",
        "session:labadmin",
        json.dumps(dict(userId=29998, sessionId="labadmin", role="ADMIN")),
        "EX",
        "300",
    )

    def prepare(i):
        oid = create(16000 + i)
        pay(16000 + i, oid, "99.00")
        until(oid, "WAIT_SHIP", "WAIT_SHIP", "SOLD", "SUCCESS")
        return oid

    with cf.ThreadPoolExecutor(4) as pool:
        ids = list(pool.map(prepare, range(12)))

    def attempt(i):
        uid = 16000 + i // 2
        oid = ids[i // 2]
        if i % 2:
            time.sleep([0, 0.025, 0.15][i // 8])
            return call(
                "/api/admin/fulfillments/ship",
                "admin",
                dict(orderId=oid, logisticsCompany="lab", logisticsNo="lab" + str(oid)),
            )[0]
        return call("/api/refunds/apply", uid, dict(orderId=oid, reason="race"))[0]

    codes = parallel(24, attempt)
    end = time.monotonic() + 60
    while True:
        rows = sql(f"""select o.id,o.status,f.status,i.status,p.status,coalesce(r.status,'-')
          from {O}t_order o join {F} f on o.id=f.order_id join {I}t_order_inventory i on o.id=i.order_id
          join {PAY} p on o.id=p.order_id left join {R} r on o.id=r.order_id
          where o.id in ({",".join(map(str, ids))})""")
        states = {int(x.split()[0]): x.split()[1:] for x in rows.splitlines()}
        wrong = []
        for j, oid in enumerate(ids):
            row = states.get(oid, [])
            refund, ship = codes[2 * j : 2 * j + 2]
            shipped = row[:4] == ["SHIPPED", "SHIPPED", "SOLD", "SUCCESS"] and row[4] in (
                "CANCEL_REJECTED",
                "-",
            )
            refunded = row == ["CLOSED", "CANCELED", "REFUNDED", "REFUNDED", "SUCCESS"]
            if not (
                (shipped and ship == 200 and (row[4] != "-" or 400 <= refund < 500))
                or (refunded and refund == 200 and 400 <= ship < 500)
            ):
                wrong.append(oid)
        if not wrong or time.monotonic() > end:
            break
        time.sleep(1)
    record("ship_race", ids=ids, codes=codes, states=states, unexpected=wrong)
    expect(not wrong, "shipping / refund inconsistency")


if __name__ == "__main__":
    exercise()
