#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")"
source connect.sh
python3 prepare.py
cd "${BENCH_REACTOR:-.work/reactor}"
mvn ${MVN_FLAGS:-} -q -pl ":group-buy-market-$1-trigger" -am -Dtest="$2" -Dsurefire.failIfNoSpecifiedTests=false -DargLine="-Xms512m -Xmx1024m" test > "../$1.log" 2>&1 || { tail -40 "../$1.log"; exit 1; }
