"""Check all synthetic coupon orders again after the real three-minute deadline."""

import time

from checks import G, I, M, O, expect, record
from lab import sql


def expired():
    query = f"""SELECT o.status,i.status,m.status,g.status,u.status,count(*)
      FROM {O}t_order o
      LEFT JOIN {I}t_order_inventory i ON i.order_id=o.id
      LEFT JOIN {M}t_order_coupon m ON m.order_id=o.id
      LEFT JOIN {G}t_group_team_member g ON g.order_id=o.id
      LEFT JOIN {M}user_coupon u ON u.user_coupon_id=o.user_coupon_id
      WHERE o.request_id LIKE 'mix-%' GROUP BY 1,2,3,4,5"""
    due, n = sql(
        f"select max(payment_deadline_at),count(*) from {O}t_order where request_id like 'mix-%'"
    ).split()
    expect(int(n) == 600, "missing mix orders")
    deadline = int(due) / 1000
    while True:
        rows = [x.split() for x in sql(query).splitlines()]
        ok = rows == [["CANCELLED", "RELEASED", "RELEASED", "CANCELED", "AVAILABLE", "600"]]
        if ok or time.time() > deadline + 125:
            break
        time.sleep(5)
    record("expiry", groups=rows, deadline=deadline, observed=time.time())
    expect(ok, "expired reservations not released")


if __name__ == "__main__":
    expired()
