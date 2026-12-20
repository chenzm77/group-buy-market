"""Contrast RPC parallelism, early handler return and virtual-thread dispatch."""

import json
import time

from arrivals import drive, write_sample
from client import ready, run
from lab import FILE, dc
from perf import out, product, switch


def snapshot(expected_virtual=False):
    ready()  # readiness uid asks the probe to snapshot and reset peak concurrency
    calls, ns, peak, active, virtual_calls, virtual_entry = map(
        int, dc("exec", "-T", "goods", "cat", "/tmp/bench-stats").split()
    )
    if active:
        raise RuntimeError("handlers still active at sample boundary")
    if bool(virtual_entry) != expected_virtual:
        raise RuntimeError(
            f"Goods handler thread mismatch: expected virtual={expected_virtual}, observed {virtual_entry}"
        )
    return calls, ns, peak, virtual_calls


def sample(phase, threads, variant, trial, rate, duration, delay=0, *, series="diagnose"):
    name = f"{phase}-{variant}-{trial}-{rate}"
    native = threads is None
    calls, ns, _, virtual_start = snapshot(native)
    elapsed, rows = drive(rate, duration, 64, product)
    end_calls, end_ns, peak, virtual_end = snapshot(native)
    n = end_calls - calls
    result = write_sample(
        out,
        series,
        rows,
        elapsed,
        name=name,
        phase=phase,
        threads=threads,
        variant=variant,
        trial=trial,
        rate=rate,
        duration=duration,
        delay=delay,
        workers=64,
        handlers=n,
        virtual_handlers=virtual_end - virtual_start,
        held_ns=end_ns - ns,
        peak=peak,
        held_ms=round((end_ns - ns) / 1e6 / n, 4) if n else None,
    )
    if virtual_end - virtual_start != (n if native else 0):
        raise RuntimeError("not all requests used the selected Dubbo executor")
    if not n or n < result["ok"] or (not native and peak > threads):
        raise RuntimeError("invalid handler counters, check provider configuration")
    return result


def compare(threads, delay, rate):
    variants = ["serial", "blocking", "direct", "manual"]
    for v in variants:
        switch("goods", v)
        run(6, product, seconds=1)
    for r in range(1, 4):
        for v in variants:
            switch("goods", v)
            sample("slow" if delay else "fast", threads, v, r, rate, 3, delay)
        variants = variants[1:] + variants[:1]


def main():
    if (out / "diagnose.jsonl").exists():
        raise RuntimeError("use a clean stack and results directory")
    ready()
    original = FILE.read_text()
    cfg = json.loads(original)
    env = cfg["services"]["goods"]["environment"]
    threads = int(env["DUBBO_PROTOCOL_THREADS"])
    run(12, product, seconds=6)
    compare(threads, 0, 600)
    switch("goods", "current")
    for r, rate in enumerate([300, 1000, 1800, 2600, 3200, 300], 1):
        sample("steps", threads, "current", r, rate, 4)
    # Recreate only Goods. The three separate provider JVMs still use 48 workers each.
    try:
        env["DUBBO_PROTOCOL_THREADS"] = "8"
        FILE.write_text(json.dumps(cfg))
        dc("up", "-d", "--force-recreate", "goods")
        for app in ("inventory", "marketing", "groupbuy"):
            dc("exec", "-T", app, "touch", "/tmp/bench-slow")
        time.sleep(8)
        ready()
        run(6, product, seconds=5)
        compare(8, 25, 60)
        compare(8, 25, 420)
        switch("goods", "current")
        recovery = sample("recovery", 8, "current", 1, 60, 5, 25)
        if recovery["ok"] != recovery["planned"]:
            raise RuntimeError("incomplete post-load recovery")
    finally:
        FILE.write_text(original)  # disposable stack is torn down by bench


if __name__ == "__main__":
    main()
