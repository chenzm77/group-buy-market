"""Rebuild the numeric report from recorded samples, never reusing the archived baseline."""

import csv
import gzip
import json
import sys
from collections import Counter, defaultdict
from pathlib import Path
from statistics import median

from arrival_report import render, render_high

root = Path(sys.argv[1])
if not root.is_dir():
    raise SystemExit("Missing result directory")
lines = [
    "# 商城压测实测数据",
    "",
    "吞吐按通过业务校验的请求计算，延迟包含失败响应，单位为毫秒。多轮展示各轮指标的中位数，样本数和成功数取总和。",
    "",
]


def read(p):
    return [json.loads(row) for row in p.read_text().splitlines()] if p.is_file() else []


seen = False
for path, title in [(root, "核心服务与对照实验"), (root / "full", "全部服务与持续流量")]:
    records = read(path / "summary.jsonl")
    checks = read(path / "checks.jsonl")
    if not records and not checks:
        continue
    seen = True
    lines += ["## " + title, ""]
    if records:
        lines += [
            "|场景|方式|并发上限|轮数|成功 / 总数|成功 / 秒|P50|P95|P99|",
            "|---|---|---:|---:|---:|---:|---:|---:|---:|",
        ]
        groups = defaultdict(list)
        for row in records:
            k = row["mode"], row["variant"], row["workers"]
            groups[k].append(row)
            if k[0] in ("window", "mixed"):
                continue
            name = "-".join([k[0], k[1], str(k[2]), str(row["round"])]) + ".csv.gz"
            with gzip.open(path / name, "rt") as f:
                counts = Counter(x["http"] + "/" + x["result"] for x in csv.DictReader(f))
            if (
                counts != row["results"]
                or sum(counts.values()) != row["n"]
                or counts["200/ok"] != row["ok"]
            ):
                raise ValueError("sample mismatch " + name)
        for (mode, v, n), rows in groups.items():
            if mode == "window":
                continue
            ok = sum(x["ok"] for x in rows)
            total = sum(x["n"] for x in rows)
            scores = "|".join(
                f"{median(x[col] for x in rows):.2f}" for col in ["success_s", "p50", "p95", "p99"]
            )
            lines.append(f"|{mode}|{v}|{n}|{len(rows)}|{ok} / {total}|{scores}|")
        lines += [""]
        if (path / "mixed.csv.gz").exists():
            with gzip.open(path / "mixed.csv.gz", "rt") as f:
                raw = list(csv.DictReader(f))
            for row in records:
                if row["mode"] != "mixed":
                    continue
                samples = [x for x in raw if row["variant"] in ("all", x["operation"])]
                counts = Counter(x["http"] + "/" + x["result"] for x in samples)
                if len(samples) != row["n"] or counts != row["results"]:
                    raise ValueError("mixed sample mismatch")
            lines += [
                "混合流量包含排队时间。all 行与各接口行是同一批样本，时间窗口按计划发起时间划分。",
                "",
                "|窗口 / 秒|成功 / 总数|P95|P99|最大值|",
                "|---|---:|---:|---:|---:|",
            ]
            for r in records:
                if r["mode"] == "window":
                    t = r["round"] * 10
                    lines.append(
                        f"|{t - 10}–{t}|{r['ok']} / {r['n']}|{r['p95']:.2f}|{r['p99']:.2f}|{r['maximum']:.2f}|"
                    )
            lines += [""]
    if checks:
        lines += [
            "### 校验记录",
            "",
            "保留每次运行及诊断重试的原始记录。字段含义见压测说明。",
            "",
            "```jsonl",
        ]
        lines.extend(json.dumps(r, ensure_ascii=False) for r in checks)
        lines += ["```", ""]
for series in ("capacity", "diagnose", "virtual"):
    path = root / series
    if (path / (series + ".jsonl")).exists():
        lines.extend(render(path, series))
        checks = read(path / "checks.jsonl")
        if checks:
            lines += [
                "[逐窗订单对账记录](capacity/checks.jsonl) · [容器资源采样](capacity/resources.csv)",
                "",
            ]
        seen = True
if (root / "high" / "high.jsonl").exists():
    lines.extend(render_high(root / "high"))
    seen = True
if not seen:
    raise SystemExit("No results found")
(root / "metrics.md").write_text("\n".join(lines))
print(root / "metrics.md")
