import csv
import gzip
import json
import os
from pathlib import Path

from client import describe, detail, purchase, ready, run
from lab import dc, sql

out = Path(os.environ["RESULTS"])
out.mkdir(parents=True, exist_ok=True)
uid = 1000


def switch(app, variant):
    flags = {
        "blocking": "blocking",
        "serial": "serial blocking",
        "sequence": "serial",
        "current": "",
        "direct": "",
        "manual": "manual",
    }[variant]
    action = "rm -f /tmp/bench-blocking /tmp/bench-serial /tmp/bench-manual"
    for flag in flags.split():
        action += " && touch /tmp/bench-" + flag
    dc("exec", "-T", app, "sh", "-c", action)


def sample(mode, variant, n, r, fn, seconds=0, count=0):
    data = run(n, fn, seconds, count)
    result = dict(mode=mode, variant=variant, workers=n, round=r, **describe(data))
    with gzip.open(out / f"{mode}-{variant}-{n}-{r}.csv.gz", "wt") as f:
        w = csv.writer(f)
        w.writerow(["sequence", "http", "result", "ms"])
        w.writerows(data[1])
    with (out / "summary.jsonl").open("a") as f:
        f.write(json.dumps(result) + "\n")
    print(result, flush=True)
    if mode in ("coupon", "normal", "group") and result["ok"] != count:
        raise RuntimeError("order rejected or missing from response, inspect saved samples")
    if result["ok"] == 0:
        raise RuntimeError("no successful responses")
    return result


def product(i):
    return detail(20001 + i % 1000)


def orders(kind, v, r, n, count):
    global uid
    offset = uid
    uid += count
    return sample(
        kind, v, n, r, lambda i: purchase(offset + i, "perf-" + str(offset + i), kind), count=count
    )


def main():
    global uid
    ready()
    if (out / "summary.jsonl").exists():
        raise RuntimeError("Choose a fresh results directory")
    if (
        sql(
            "select count(*) from group_buy_market_order.t_order_create_process where request_id like 'perf-%'"
        )
        != "0"
    ):
        raise RuntimeError("reset before perf")
    try:
        for v in ["serial", "blocking", "current"]:
            switch("goods", v)
            print("warmup", v, describe(run(8, product, seconds=2)), flush=True)
        variants = ["serial", "blocking", "current"]
        for r in range(1, 4):
            for v in variants:
                switch("goods", v)
                sample("goods", v, 16, r, product, seconds=4)
            variants = variants[1:] + variants[:1]
        switch("goods", "current")
        for n in [4, 48, 96, 8]:
            sample("step", "current", n, 1, product, seconds=4)
        for v in ["sequence", "current"]:
            switch("order", v)
            print(
                "warmup",
                v,
                describe(
                    run(6, lambda i: purchase(uid + i, "perf-" + str(uid + i), "coupon"), count=36)
                ),
                flush=True,
            )
            uid += 36
        for r in range(1, 4):
            for v in ["sequence", "current"] if r % 2 else ["current", "sequence"]:
                switch("order", v)
                orders("coupon", v, r, 10, 120)
        switch("order", "current")
        for r in range(1, 4):
            for k in ["normal", "group"]:
                orders(k, "current", r, 10, 120)
    finally:
        for app in ["order", "goods"]:
            switch(app, "current")


if __name__ == "__main__":
    main()
