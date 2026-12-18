#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
source env.sh
mkdir -p .work/full
bundle() {
    local folder="$1" targets=""
    shift
    export BENCH_REACTOR="$PWD/.work/full/$folder"
    python3 prepare.py
    if [[ "$folder" == src && "${ORIGINAL:-0}" != 1 ]]; then python3 system/instrument.py; fi
    for m in "$@"; do targets="${targets:+$targets,}:group-buy-market-$m-trigger"; done
    (cd "$BENCH_REACTOR"; mvn ${MVN_FLAGS:-} -q -Dmaven.test.skip=true -pl "$targets" -am package)
}
if [ "${1:-core}" != more ]; then
    bundle src order goods groupbuy marketing inventory auth user
    case "$(uname -m)" in arm64|aarch64) arch=arm64;; x86_64) arch=amd64;; *) exit 2;; esac
    (cd ../group-buy-market-gateway; CGO_ENABLED=0 GOOS=linux GOARCH=$arch go build -mod=readonly -o ../benchmarks/.work/full/gateway ./cmd/gateway)
fi
if [ "${1:-core}" != core ]; then bash system/channel.sh; bundle more search payment fulfillment refund media; fi
