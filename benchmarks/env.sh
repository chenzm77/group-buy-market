# Run from benchmarks/. One self-contained stack per checkout.
export PATH="/Applications/Docker.app/Contents/Resources/bin:/Applications/IntelliJ IDEA.app/Contents/plugins/maven/lib/maven3/bin:$PATH"
mkdir -p .work results
if [ ! -f .work/env ]; then
  (umask 077; printf 'export BENCH_PASSWORD=%s\nexport COMPOSE_PROJECT_NAME=gbmbench%s\n' "$(openssl rand -hex 16)" "$(openssl rand -hex 5)" >.work/env)
fi
source .work/env
export BENCH_RESULTS="${BENCH_RESULTS:-$PWD/results}"
mkdir -p "$BENCH_RESULTS"
