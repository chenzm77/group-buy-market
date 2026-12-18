#!/usr/bin/env bash
# Usage: bash benchmarks/run.sh [all|goods|inventory|gateway]
set -euo pipefail
cd "$(dirname "$0")"
target=${1:-all}
case "$target" in all|goods|inventory|gateway) ;; *) echo "all | goods | inventory | gateway"; exit 2;; esac
mkdir -p .work
BENCH_RESULTS=$(mktemp -d "$PWD/.work/run-XXXXXXXX")
export BENCH_RESULTS
export EXTRA=0
echo "Results: $BENCH_RESULTS"
source env.sh
if [ -n "$(docker compose ps -aq)" ]; then
    echo "This benchmark stack is already running. Do not share its data between runs."; exit 1
fi
BENCH_REACTOR=$(mktemp -d "$PWD/.work/reactor-XXXXXXXX")
export BENCH_REACTOR
trap 'docker compose down -v' EXIT
docker compose up -d --wait
bash environment.sh
if [[ $target == all || $target == goods ]]; then
    bash java.sh goods GoodsBench
fi
if [[ $target == all || $target == inventory ]]; then
    bash java.sh inventory InventoryBench,InventoryReservationMySqlTest
    grep -h 'Tests run:' "$BENCH_REACTOR"/group-buy-market-inventory/group-buy-market-inventory-trigger/target/surefire-reports/*Inventory*.txt > "$BENCH_RESULTS/inventory-tests.txt"
fi
if [[ $target == all || $target == gateway ]]; then
    bash gateway.sh
    if [[ ${QUICK:-0} != 1 ]]; then
        EXTRA=1 BENCH_RESULTS="$BENCH_RESULTS/extra" bash gateway.sh
    fi
fi
if [[ $target == all && ${QUICK:-0} != 1 ]]; then
    python3 report.py "$BENCH_RESULTS"
fi
echo "Done: $BENCH_RESULTS"
