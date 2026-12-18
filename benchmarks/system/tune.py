"""Isolated thread-count contrast on GroupBuy, no source changes."""

import collections
import json
import re
import time

from client import ready, run
from lab import FILE, dc
from perf import out, product, sample


def change(threads):
    cfg = json.loads(FILE.read_text())
    cfg["services"]["groupbuy"]["environment"]["DUBBO_PROTOCOL_THREADS"] = str(threads)
    FILE.write_text(json.dumps(cfg))
    dc("up", "-d", "--force-recreate", "groupbuy")
    time.sleep(11)
    ready()


def measure(threads):
    run(16, product, seconds=6)
    for r in range(1, 4):
        sample("peak", str(threads), 96, r, product, seconds=5)
    entries = dc("logs", "--since", "17s", "goods")
    errors = collections.Counter(
        re.findall(r"Server side\([0-9.]+,(\d+)\) thread pool is exhausted", entries)
    )
    with (out / "pool.jsonl").open("a") as f:
        f.write(json.dumps(dict(threads=threads, mentions=errors)) + "\n")


if __name__ == "__main__":
    original = FILE.read_text()
    try:
        for n in [48, 112]:
            change(n)
            measure(n)
    finally:
        # Runner disposes this isolated stack immediately after these samples.
        FILE.write_text(original)
