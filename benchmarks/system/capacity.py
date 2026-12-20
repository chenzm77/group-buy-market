"""Real twelve-service build. Ramp a fixed mix, then return to baseline."""

import concurrent.futures as cf
import os
import threading
import time

from arrivals import OPERATIONS, drive, write_sample
from checks import O, audit, expect, record, warmup
from client import order, ready, run
from lab import sql, wait
from mixed import operation, search, stats
from perf import out, product


def exercise(soak):
    ready()
    wait("search", lambda: search(0) == (200, "ok"), 60)
    warmup()
    c, d = order(9000, "baseline-read", "normal")
    expect(c == 200 and d.get("orderId"), "baseline order")
    run(6, product, seconds=4)
    run(4, search, seconds=3)
    buyer = 1000
    rates = [100, 300, 600, 1000, 100] + [100] * (soak // 10)
    for trial, rate in enumerate(rates, 1):
        prefix = f"cap-{trial}-"

        def request(i):
            # Walk the full detail hot set despite the 20-request mix.
            if OPERATIONS[i % 20] == "detail":
                return product(i // 20 * 10 + i % 20)
            return operation(i, d["orderId"], prefix, buyer)

        elapsed, rows = drive(rate, 10, 64, request)
        meta = write_sample(
            out,
            "capacity",
            rows,
            elapsed,
            name=f"mix-{trial}-{rate}",
            trial=trial,
            rate=rate,
            duration=10,
            workers=64,
        )
        acknowledged = {
            prefix + str(i)
            for i, code, result, *_ in rows
            if OPERATIONS[i % 20] == "create" and code == 200 and result == "ok"
        }
        start = time.monotonic()
        created = set(
            sql(f"select request_id from {O}t_order where request_id like '{prefix}%'").split()
        )
        record(
            "orders-" + prefix,
            acknowledged=len(acknowledged),
            created=len(created),
            missing=len(acknowledged - created),
            unacknowledged=len(created - acknowledged),
        )
        expect(acknowledged == created, "order acknowledgements disagree with committed orders")
        audit(prefix, len(acknowledged))
        record("drain-" + prefix, seconds=round(time.monotonic() - start, 3))
        if trial >= 5:
            expect(meta["ok"] == meta["planned"], "incomplete baseline after ramp")
        buyer += rate // 2


if __name__ == "__main__":
    soak = int(os.environ.get("BENCH_SOAK_SECONDS", 0))
    if not 0 <= soak <= 3000 or soak % 10:
        raise ValueError("extra 100/s windows require multiples of 10 s, max 3000 s")
    if (out / "capacity.jsonl").exists():
        raise RuntimeError("use a fresh stack")
    stop = threading.Event()
    with cf.ThreadPoolExecutor(1) as pool:
        monitor = pool.submit(stats, stop)
        try:
            exercise(soak)
        finally:
            stop.set()
            monitor.result()
