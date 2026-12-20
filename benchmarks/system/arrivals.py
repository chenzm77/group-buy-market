"""Fixed-rate arrivals. Never hide late dispatches or a full load generator."""

import concurrent.futures as cf
import csv
import gzip
import json
import threading
import time
from collections import Counter
from math import ceil

OPERATIONS = ("detail",) * 10 + ("search",) * 5 + ("profile",) * 2 + ("readOrder",) * 2 + ("create",)


HEADER = ("sequence", "http", "result", "scheduled_ms", "dispatch_ms", "http_ms", "total_ms")


def drive(rate, seconds, workers, request, late_ms=20):
    slots = threading.BoundedSemaphore(workers)
    samples = [None] * (rate * seconds)

    def execute(i, due):
        try:
            sent = time.monotonic()
            delay = (sent - due) * 1000
            if delay > late_ms:
                return i, 0, "late", round(i * 1000 / rate, 4), round(delay, 4), None, None
            code, result = request(i)
            end = time.monotonic()
            return (
                i,
                code,
                result,
                round(i * 1000 / rate, 4),
                round(delay, 4),
                round((end - sent) * 1000, 4),
                round((end - due) * 1000, 4),
            )
        finally:
            slots.release()

    with cf.ThreadPoolExecutor(workers) as pool:
        start = time.monotonic()
        for i in range(len(samples)):
            due = start + i / rate
            remaining = due - time.monotonic()
            while remaining > 0:
                time.sleep(min(remaining, 0.002))
                remaining = due - time.monotonic()
            if slots.acquire(False):
                samples[i] = pool.submit(execute, i, due)
            else:
                samples[i] = (i, 0, "full", round(i * 1000 / rate, 4), None, None, None)
        data = [s.result() if isinstance(s, cf.Future) else s for s in samples]
        return max(seconds, time.monotonic() - start), data


def describe_arrivals(rows, elapsed):
    counts = Counter(f"{code}/{result}" for _, code, result, *_ in rows)
    sent = [s for s in rows if s[-1] is not None]

    def pct(col, q):
        if not sent:
            return None
        return round(sorted(s[col] for s in sent)[ceil(len(sent) * q) - 1], 3)

    ok = counts["200/ok"]
    return dict(
        planned=len(rows),
        sent=len(sent),
        dropped=len(rows) - len(sent),
        ok=ok,
        partial=sum(s[1] == 200 and s[2] != "ok" for s in sent),
        complete_s=round(ok / elapsed, 2),
        dispatch95=pct(4, 0.95),
        http95=pct(5, 0.95),
        p50=pct(6, 0.50),
        p95=pct(6, 0.95),
        p99=pct(6, 0.99),
        counts=dict(counts),
    )


def write_sample(folder, series, rows, elapsed, **meta):
    elapsed = round(elapsed, 6)
    result = dict(**meta, elapsed=elapsed, **describe_arrivals(rows, elapsed))
    with gzip.open(folder / (meta["name"] + ".csv.gz"), "wt") as f:
        w = csv.writer(f)
        w.writerow(HEADER)
        w.writerows(rows)
    with (folder / (series + ".jsonl")).open("a") as f:
        f.write(json.dumps(result) + "\n")
    print(result, flush=True)
    return result
