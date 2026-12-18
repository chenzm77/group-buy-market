#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")"
source connect.sh
bash gateway/build.sh
export BENCH_CONTROL=$(mktemp -d "$PWD/.work/gw-XXXXXXXX")
bash java.sh goods GoodsProvider >.work/provider.log 2>&1 &
pid=$!
cleanup(){
    rc=$?
    trap - EXIT
    touch "$BENCH_CONTROL/stop"
    wait "$pid" || { tail -20 .work/provider.log; rc=1; }
    exit "$rc"
}
trap cleanup EXIT
for i in {1..100}; do
    if [ -s "$BENCH_CONTROL/port" ]; then break; fi
    if ! kill -0 "$pid" 2>/dev/null; then tail -20 .work/provider.log; exit 1; fi
    sleep 1
done
test -s "$BENCH_CONTROL/port"
if grep "Start NettyServer bind" .work/goods.log | grep -v -q "127.0.0.1:"; then echo "Non-loopback Dubbo listener"; exit 1; fi
.work/load > .work/http.log 2>&1 || { tail -24 .work/http.log; exit 1; }
go tool pprof -top -nodecount=30 .work/server "$BENCH_CONTROL/cpu.out" > "$BENCH_RESULTS/cpu.txt"
go tool pprof -top -inuse_space -nodecount=30 .work/server "$BENCH_CONTROL/heap.out" > "$BENCH_RESULTS/heap.txt"
go tool pprof -top -alloc_space -nodecount=30 .work/server "$BENCH_CONTROL/heap.out" > "$BENCH_RESULTS/alloc.txt"
if [[ ${EXTRA:-0} == 1 || ${QUICK:-0} == 1 ]]; then exit 0; fi
cd ../group-buy-market-gateway
go test -mod=readonly ./internal/route -run '^$' -bench '^BenchmarkDispatch$' -benchmem -benchtime=1s -count=5 > "$BENCH_RESULTS/route.txt"
