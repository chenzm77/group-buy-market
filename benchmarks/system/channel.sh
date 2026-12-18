#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
mkdir -p .work/full
case "$(uname -m)" in arm64|aarch64) arch=arm64;; x86_64) arch=amd64;; *) exit 2;; esac
CGO_ENABLED=0 GOOS=linux GOARCH=$arch go build -o .work/full/channel ./system/channel.go
for k in channel merchant; do
    openssl genrsa 2048 2>/dev/null | openssl pkcs8 -topk8 -nocrypt -out ".work/full/$k.pem"
done
openssl rsa -in .work/full/channel.pem -pubout -out .work/full/channel.pub 2>/dev/null
