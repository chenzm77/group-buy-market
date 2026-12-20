"""Full assembly: search throughput, then scheduled traffic with queue time included."""

import concurrent.futures as cf
import csv
import gzip
import json
import subprocess
import threading
import time
from urllib.parse import quote

from arrivals import OPERATIONS
from checks import audit, expect, record
from client import call, describe, order, purchase, ready, run
from lab import dc, sql, wait
from perf import out, product, sample


def search(i):
    path = (
        "/api/search/products?keyword="
        + quote("运动鞋")
        + "&queryType=KEYWORD_DEFAULT&page="
        + str(i % 5 + 1)
    )
    code, d, _ = call(path, 20001 + i % 1000)
    items = d.get("items") or []
    ok = (
        d.get("currentPage") == i % 5 + 1
        and len(items) == 20
        and len({x.get("spuId") for x in items}) == 20
        and all(
            x.get("spuId") and x.get("displayPrice") and not x.get("couponPriceUnavailable")
            for x in items
        )
    )
    return code, "ok" if ok else str(d.get("code", "partial"))


def stats(stop):
    ids = dc("ps", "-q").splitlines()
    with (out / "resources.csv").open("w") as f:
        w = csv.writer(f)
        w.writerow(["unix_time", "container", "cpu", "memory", "pids"])
        while not stop.is_set():
            lines = subprocess.check_output(
                [
                    "docker",
                    "stats",
                    "--no-stream",
                    "--format",
                    "{{.Name}}|{{.CPUPerc}}|{{.MemUsage}}|{{.PIDs}}",
                    *ids,
                ],
                text=True,
                timeout=30,
            )
            for line in lines.splitlines():
                name, *values = line.split("|")
                w.writerow([int(time.time()), name.split("-", 1)[-1], *values])
            f.flush()
            stop.wait(6)


def operation(i, order_id, prefix="mix-", first_buyer=4000):
    op = OPERATIONS[i % 20]
    if op == "detail":
        return product(i)
    if op == "search":
        return search(i)
    if op == "profile":
        uid = 20001 + i % 1000
        code, d, _ = call("/api/users/profile", uid)
        return code, "ok" if d.get("phone") == "138%08d" % uid else "invalid"
    if op == "readOrder":
        code, d, _ = call("/api/orders/detail?orderId=" + str(order_id), 9000)
        return code, "ok" if d.get("addressId") == 9000 and d.get("amount") == 9900 else "invalid"
    return purchase(first_buyer + i // 20, prefix + str(i), "coupon")


def mixed(order_id, windows=12):
    def execute(i, scheduled):
        code, result = operation(i, order_id)
        return i, code, result, round((time.monotonic() - scheduled) * 1000, 4), OPERATIONS[i % 20]

    future = []
    with cf.ThreadPoolExecutor(24) as pool:
        start = time.monotonic()
        for i in range(windows * 1000):
            due = start + i / 100
            time.sleep(max(0, due - time.monotonic()))
            future.append(pool.submit(execute, i, due))
        samples = [f.result() for f in future]
        duration = time.monotonic() - start
    with gzip.open(out / "mixed.csv.gz", "wt") as f:
        w = csv.writer(f)
        w.writerow(["sequence", "http", "result", "ms", "operation"])
        w.writerows(samples)
    with (out / "summary.jsonl").open("a") as f:
        for j in range(windows):
            part = samples[j * 1000 : (j + 1) * 1000]
            row = dict(
                mode="window", variant="100rps", workers=24, round=j + 1, **describe((10, part))
            )
            f.write(json.dumps(row) + "\n")
        for op in ["all", "detail", "search", "profile", "readOrder", "create"]:
            part = [s for s in samples if op == "all" or s[-1] == op]
            row = dict(mode="mixed", variant=op, workers=24, round=1, **describe((duration, part)))
            f.write(json.dumps(row) + "\n")
            print(row, flush=True)
    audit("mix-", windows * 50)
    expect(all(s[1:3] == (200, "ok") for s in samples), "mixed response errors, see mixed.csv.gz")


if __name__ == "__main__":
    ready()
    expect(
        sql(
            "select count(*) from group_buy_market_order.t_order_create_process where request_id like 'mix-%'"
        )
        == "0",
        "reset before mixed",
    )
    wait("search", lambda: search(0) == (200, "ok"), 30)
    c, d, _ = call(
        "/api/media/uploads/create",
        123,
        dict(fileName="lab.png", contentType="image/png", size=128, usage="AVATAR"),
    )
    expect(
        c == 200 and d.get("assetId") and d.get("uploadUrl") and d.get("requiredHeaders"), "presign"
    )
    record("presign", status=c, headers=list(d["requiredHeaders"]))
    run(4, search, seconds=3)
    for r in range(1, 4):
        sample("search", "current", 8, r, search, seconds=4)
    c, d = order(9000, "prep-9000", "normal")
    expect(c == 200 and d.get("orderId"), "test order")
    stop = threading.Event()
    with cf.ThreadPoolExecutor(1) as pool:
        monitor = pool.submit(stats, stop)
        try:
            mixed(d["orderId"])
        finally:
            stop.set()
            monitor.result()
