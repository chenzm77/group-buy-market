"""Test Dubbo's own threadpool=virtual, with no extra handoff in the measured native variants."""

import json
import sys
import time

from arrivals import drive, write_sample
from client import detail, run
from diagnose import sample, snapshot
from lab import FILE, dc
from perf import out, product, switch


def slowdown(enabled):
    for provider in ("inventory", "marketing", "groupbuy"):
        action = ["touch"] if enabled else ["rm", "-f"]
        dc("exec", "-T", provider, *action, "/tmp/bench-slow")


def warm_variants(threads):
    variants = ["direct", "blocking"] if threads is None else ["direct", "blocking", "manual"]
    for variant in variants:
        switch("goods", variant)
        snapshot(threads is None)
        run(6, product, seconds=2)
    return variants


def measure(threads, delay):
    mode = "native" if threads is None else f"fixed{threads}"
    variants = warm_variants(threads)
    # Same three outgoing requests in every variant. "blocking" joins their composed result.
    for rate in [420] if delay else [300, 600]:
        for r in (1, 2, 3):
            for v in variants:
                switch("goods", v)
                sample(mode, threads, v, r, rate, 3, delay, series="virtual")
            variants = variants[1:] + variants[:1]


def high(threads):
    """Persist samples before checking recovery, including a stalled last window."""
    mode = "native" if threads is None else "fixed48"
    variants = warm_variants(threads)
    for rate in (600, 1800):
        for trial in (1, 2, 3):
            for variant in variants:
                switch("goods", variant)
                snapshot(threads is None)
                elapsed, rows = drive(rate, 3, 64, product)
                name = f"{mode}-{variant}-{trial}-{rate}"
                write_sample(
                    out,
                    "high",
                    rows,
                    elapsed,
                    name=name,
                    phase=mode,
                    variant=variant,
                    trial=trial,
                    rate=rate,
                    duration=3,
                    workers=64,
                )
                for _ in range(3):
                    if detail(29999) == (200, "ok"):
                        break
                    time.sleep(1)
                else:
                    dc("exec", "-T", "goods", "touch", "/tmp/bench-dump")
                    time.sleep(2)
                    (out / (name + ".threads")).write_text(
                        dc(
                            "exec",
                            "-T",
                            "goods",
                            "cat",
                            "/tmp/bench-threads.txt",
                            check=False,
                        )
                    )
                    (out / (name + ".failed")).write_text("Three incomplete readiness responses")
                    return
            variants = variants[1:] + variants[:1]


def main():
    stress = sys.argv[1:] == ["high"]
    original = FILE.read_text()
    cfg = json.loads(original)
    env = cfg["services"]["goods"]["environment"]
    if (
        env.get("DUBBO_PROTOCOL_THREADPOOL") != "virtual"
        or (out / "virtual.jsonl").exists()
        or (out / "high.jsonl").exists()
    ):
        raise RuntimeError("start from a fresh bench virtual stack")
    try:
        for threads in (None, 48) if stress else (None, 48, 8):
            if threads is not None:
                env.update(
                    DUBBO_PROTOCOL_THREADPOOL="fixed",
                    DUBBO_PROTOCOL_THREADS=str(threads),
                )
                FILE.write_text(json.dumps(cfg))
                dc("up", "-d", "--force-recreate", "goods")
                time.sleep(8)
            slowdown(threads == 8)
            switch("goods", "direct")
            snapshot(threads is None)
            run(6, product, seconds=6)
            if stress:
                high(threads)
                (out / ("native.log" if threads is None else "fixed48.log")).write_text(
                    dc("logs", "goods")
                )
                continue
            if threads != 8:
                measure(threads, 0)
                slowdown(True)
            measure(threads, 25)
    finally:
        FILE.write_text(original)  # bench disposes the stack after this test


if __name__ == "__main__":
    main()
