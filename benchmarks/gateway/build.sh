#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
b="$PWD"
mkdir -p .work
python3 - <<'PY'
from pathlib import Path
import json, os
p=Path.cwd()
go=p.parent/'group-buy-market-gateway/internal'
overlay={str(go/'route/bench.go'):str(p/'gateway/route.go'),str(go/'rpc/bench_test.go'):str(p/'gateway/server_test.go')}
if os.getenv('EXTRA')=='1':
    source=go/'httpapi/http_proxy.go'
    proxy=source.read_text()
    start='reverseProxy := &httputil.ReverseProxy{'
    assert proxy.count(start)==1
    proxy=proxy.replace(start, '''var buffers httputil.BufferPool
    if httpRequest.URL.Path=="/api/pooled" { buffers=&benchPool }
    reverseProxy := &httputil.ReverseProxy{
        BufferPool: buffers,''')
    proxy+='''
type benchBuffers struct{ sync.Pool }
var benchPool benchBuffers
func (b *benchBuffers) Get() []byte {
    if v:=b.Pool.Get(); v!=nil {return v.([]byte)}
    return make([]byte,32*1024)
}
func (b *benchBuffers) Put(buf []byte) { b.Pool.Put(buf) }
'''
    output=p/'.work/pooled.go'
    output.write_text(proxy)
    overlay[str(source)]=str(output)
Path('.work/go.json').write_text(json.dumps(dict(Replace=overlay)))
PY
cd ../group-buy-market-gateway
go test -mod=readonly -overlay="$b/.work/go.json" -c -o "$b/.work/server" ./internal/rpc
go build -o "$b/.work/load" "$b/gateway/load.go"
