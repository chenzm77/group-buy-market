"""Verify fixed-rate measurements from raw samples, including missed arrivals."""

import csv
import gzip
import json
import os
from collections import Counter, defaultdict
from statistics import median

from arrivals import OPERATIONS, HEADER, describe_arrivals


def load_rows(path, meta):
    name = meta["name"]
    raw = []
    with gzip.open(path / (name + ".csv.gz"), "rt") as f:
        reader = csv.reader(f)
        if tuple(next(reader)) != HEADER:
            raise ValueError("unexpected columns " + name)
        for seq, code, label, *times in reader:
            if int(seq) != len(raw) or len(times) != 4:
                raise ValueError("missing or duplicate sequence " + name)
            raw.append((int(seq), int(code), label, *(float(t) if t else None for t in times)))
    rebuilt = describe_arrivals(raw, meta["elapsed"])
    if len(raw) != meta["duration"] * meta["rate"] or any(meta[k] != v for k, v in rebuilt.items()):
        raise ValueError("arrival sample mismatch " + name)
    return raw


def value(x):
    return "—" if x is None else f"{x:.2f}"


def manual_variant(data):
    # Historical comparisons called the manual handoff "current".
    return "manual" if any(r["variant"] == "manual" for r in data) else "current"


def verify_plan(data, diag):
    if diag:
        expected = Counter(
            (phase, rate, variant, trial)
            for phase, rate in [("fast", 600), ("slow", 60), ("slow", 420)]
            for variant in ["serial", "blocking", "direct", manual_variant(data)]
            for trial in [1, 2, 3]
        )
        expected.update(
            ("steps", rate, "current", trial)
            for trial, rate in enumerate([300, 1000, 1800, 2600, 3200, 300], 1)
        )
        expected[("recovery", 60, "current", 1)] = 1
        actual = Counter((r["phase"], r["rate"], r["variant"], r["trial"]) for r in data)
        if actual != expected:
            raise ValueError("incomplete detail comparison")
    else:
        rates = [100, 300, 600, 1000, 100] + [100] * (len(data) - 5)
        if [(r["trial"], r["rate"]) for r in data] != list(enumerate(rates, 1)):
            raise ValueError("incomplete mixed ramp")


def verify_virtual(data):
    """Check actual entry threads as well as the requested executor and workload."""
    manual = manual_variant(data)
    expected = Counter(
        (engine, variant, rate, trial)
        for engine in ("native", "fixed48", "fixed8")
        for variant in ("direct", "blocking", manual)
        if not (engine == "native" and variant == manual)
        for rate in (300, 600, 420)
        if engine != "fixed8" or rate == 420
        for trial in (1, 2, 3)
    )
    actual = Counter((r["phase"], r["variant"], r["rate"], r["trial"]) for r in data)
    if actual != expected:
        raise ValueError("incomplete Dubbo virtual thread comparison")
    for r in data:
        native = r["phase"] == "native"
        if (
            r["threads"] != {"native": None, "fixed48": 48, "fixed8": 8}[r["phase"]]
            or r["virtual_handlers"] != (r["handlers"] if native else 0)
            or r["duration"] != 3
            or r["workers"] != 64
            or r["delay"] != (25 if r["rate"] == 420 else 0)
        ):
            raise ValueError("executor or workload mismatch " + r["name"])


def timely(rows, budget):
    return sum(
        code == 200 and label == "ok" and total is not None and total <= budget
        for _, code, label, _, _, _, total in rows
    )


def verify_orders(checks, trial, raw):
    suffix = f"cap-{trial}-"
    orders = checks["orders-" + suffix]
    audit = checks["audit-" + suffix]
    count = sum(OPERATIONS[s[0] % 20] == "create" and s[1:3] == (200, "ok") for s in raw)
    if (
        orders["acknowledged"] != count
        or orders["created"] != count
        or orders["missing"]
        or orders["unacknowledged"]
        or audit["actual"].get("COMMITTED", 0) != count
        or audit["actual"].get("ABORTED", 0)
        or any(audit[k] for k in ["wrong", "stock", "quota", "team"])
    ):
        raise ValueError("order audit mismatch " + suffix)


def render(path, series):
    budget = int(os.environ.get("BENCH_BUDGET_MS", "100"))
    if budget <= 0:
        raise ValueError("BENCH_BUDGET_MS must be positive")
    data = [json.loads(row) for row in (path / (series + ".jsonl")).read_text().splitlines()]
    virtual = series == "virtual"
    diag = virtual or series == "diagnose"
    title = "商品详情并行与线程占用" if diag else "十二服务混合流量"
    if virtual:
        title = "商品详情 · Dubbo 原生虚拟线程对照"
    lines = [
        "## " + title,
        "",
        "所有时间单位为毫秒。完整吞吐按业务通过数除以含尾部排空的窗口时长。未发出单列，分位数覆盖实际发起的所有响应，包含错误和客户端排队。HTTP P95 从客户端发起调用开始计时。",
        "",
        f"按时完成率以 {budget} ms 为示例预算，用在预算内通过业务校验的请求数除以全部计划数。该预算可配置，不代表线上承诺。",
        "",
        "|样本|计划 / 秒|完整 / 计划|按时完成率|未发出|200 缺项|其他失败|完整 / 秒|调度 P95|HTTP P95|P50|P95|P99|"
        + ("方法均耗时|峰值并发|" if diag else ""),
        "|---|" + "---:|" * (14 if diag else 12),
    ]
    groups = defaultdict(list)
    if not data or len({r["name"] for r in data}) != len(data):
        raise ValueError("missing or duplicate windows")
    if virtual:
        verify_virtual(data)
        lines[2:2] = [
            f"native 为 Dubbo 原生虚拟线程，fixed48 和 fixed8 为固定平台线程。direct 直接返回 Future，blocking 在入口等待并行结果，{manual_variant(data)} 为手工创建虚拟线程的实现。",
            "",
            "300 和 600 请求/秒使用本机下游。420 请求/秒给三个下游查询各增加约 25 ms。方法均耗时是入口方法的墙钟时间，含 join 等待，不代表占用 CPU 或虚拟线程载体的时间。",
            "",
        ]
    else:
        verify_plan(data, diag)
    if not diag:
        checks = {x["name"]: x for x in map(json.loads, (path / "checks.jsonl").read_text().splitlines())}
    for r in data:
        raw = load_rows(path, r)
        if not raw:
            raise ValueError("no planned arrivals")
        if diag:
            successful = [s for s in raw if s[1:3] == (200, "ok")]
            complete = describe_arrivals(successful, r["elapsed"])
            r.update(ok50=complete["p50"], ok95=complete["p95"])
            if (
                not r["handlers"]
                or r["handlers"] < r["ok"]
                or (r["threads"] is not None and r["peak"] > r["threads"])
                or round(r["held_ns"] / 1e6 / r["handlers"], 4) != r["held_ms"]
            ):
                raise ValueError("handler counters disagree with sample " + r["name"])
            if virtual or r["phase"] in ("fast", "slow"):
                groups[(r["phase"], r["rate"], r["variant"])].append(r)
        else:
            verify_orders(checks, r["trial"], raw)
            for op in ("detail", "search", "profile", "readOrder", "create"):
                groups[(r["trial"], r["rate"], op)].append(
                    describe_arrivals([s for s in raw if OPERATIONS[s[0] % 20] == op], r["elapsed"])
                )
        metrics = ["complete_s", "dispatch95", "http95", "p50", "p95", "p99"] + (
            ["held_ms", "peak"] if diag else []
        )
        lines.append(
            f"|{r['name']}|{r['rate']}|{r['ok']} / {r['planned']}|{timely(raw, budget) / r['planned']:.2%}|{r['dropped']}|{r['partial']}|{r['sent'] - r['ok'] - r['partial']}|"
            + "|".join(value(r[k]) for k in metrics)
            + "|"
        )
    lines += [
        "",
        "### " + ("同条件三轮中位数" if diag else "各窗口分接口表现"),
        "",
        "|场景|计划总速率|方式或接口|完整 / 计划|完整 / 秒|P50|P95|P99|"
        + ("成功 P50|成功 P95|方法均耗时|" if diag else "未发出|200 缺项|其他失败|"),
        "|---|---:|---|---:|---:|---:|---:|---:|" + "---:|" * 3,
    ]
    for (phase, rate, variant), parts in groups.items():
        cols = ["complete_s", "p50", "p95", "p99"] + (["ok50", "ok95", "held_ms"] if diag else [])
        scores = [
            value(median(p[k] for p in parts)) if all(p[k] is not None for p in parts) else "—"
            for k in cols
        ]
        if not diag:
            p = parts[0]
            scores.extend(map(str, [p["dropped"], p["partial"], p["sent"] - p["ok"] - p["partial"]]))
        lines.append(
            f"|{phase}|{rate}|{variant}|{sum(p['ok'] for p in parts)} / {sum(p['planned'] for p in parts)}|"
            + "|".join(scores)
            + "|"
        )
    if virtual:
        lines += ["", "### 入口线程实测", "", "|执行器|虚拟线程调用数|方法调用数|", "|---|---:|---:|"]
        for engine in ("native", "fixed48", "fixed8"):
            parts = [r for r in data if r["phase"] == engine]
            lines.append(
                f"|{engine}|{sum(p['virtual_handlers'] for p in parts)}|{sum(p['handlers'] for p in parts)}|"
            )
    return lines + [""]


def render_high(path):
    """A readiness failure terminates one executor's sequence. Never fill in unrun windows."""
    data = [json.loads(row) for row in (path / "high.jsonl").read_text().splitlines()]
    lines = [
        "## 商品详情 · 高负载诊断",
        "",
        "每窗 3 秒，最多 64 个在途。P95 单位为毫秒，包含错误响应。连续三次就绪检查失败即停止该执行器的测量。各行独立，缺失窗口没有补零。",
        "",
        "|窗口|完整 / 计划|未发出|200 缺项|其他失败|完整 / 秒|P95|窗后检查|",
        "|---|---:|---:|---:|---:|---:|---:|---|",
    ]
    expected = []
    for engine in ("native", "fixed48"):
        variants = ["direct", "blocking"] if engine == "native" else ["direct", "blocking", manual_variant(data)]
        schedule = []
        for rate in (600, 1800):
            for trial in (1, 2, 3):
                schedule.extend((engine, v, trial, rate) for v in variants)
                variants = variants[1:] + variants[:1]
        for phase, variant, trial, rate in schedule:
            name = f"{phase}-{variant}-{trial}-{rate}"
            expected.append((name, phase, variant, trial, rate))
            if (path / (name + ".failed")).exists():
                break
    actual = [(r["name"], r["phase"], r["variant"], r["trial"], r["rate"]) for r in data]
    if actual != expected:
        raise ValueError("incomplete high load diagnostic")
    for r in data:
        load_rows(path, r)
        if r["workers"] != 64 or r["duration"] != 3:
            raise ValueError("workload mismatch " + r["name"])
        status = "失败，停止该组" if (path / (r["name"] + ".failed")).exists() else "通过"
        lines.append(
            f"|{r['name']}|{r['ok']} / {r['planned']}|{r['dropped']}|{r['partial']}|"
            f"{r['sent'] - r['ok'] - r['partial']}|{r['complete_s']:.2f}|{value(r['p95'])}|{status}|"
        )
    groups = defaultdict(list)
    for r in data:
        if r["rate"] == 1800:
            groups[(r["phase"], r["variant"])].append(r)
    lines += [
        "",
        "### 计划每秒 1,800 次，三轮完整的组合",
        "",
        "|执行器|方式|完整 / 计划|未发出|200 缺项|其他失败|完整 / 秒中位数|P95 中位数|",
        "|---|---|---:|---:|---:|---:|---:|---:|",
    ]
    for (phase, variant), parts in groups.items():
        if len(parts) != 3:
            continue
        totals = Counter()
        for r in parts:
            totals.update({k: r[k] for k in ("planned", "ok", "dropped", "sent", "partial")})
        errors = totals["sent"] - totals["ok"] - totals["partial"]
        p95 = median(p["p95"] for p in parts) if all(p["p95"] is not None for p in parts) else None
        lines.append(
            f"|{phase}|{variant}|{totals['ok']} / {totals['planned']}|{totals['dropped']}|"
            f"{totals['partial']}|{errors}|{median(p['complete_s'] for p in parts):.2f}|{value(p95)}|"
        )
    return lines + [""]
