#!/bin/bash
# 检查 install.sh 内嵌的程序文件与 files/、uninstall.sh 一致（CI 用；不一致时运行 build.sh）
set -euo pipefail
cd "$(dirname "$0")"
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
awk '/^read -r -d .. DSH_PAYLOAD <</{f=1;next} /^__DSH_PAYLOAD__$/{f=0} f' install.sh | base64 -d | tar -xz -C "$tmp"
mkdir -p "$tmp/expect"; cp -r files/. "$tmp/expect/"; cp uninstall.sh "$tmp/expect/"; rm -rf "$tmp/expect/node_modules" "$tmp/expect/package-lock.json"
mkdir -p "$tmp/got"; (cd "$tmp" && find . -maxdepth 1 -mindepth 1 ! -name expect ! -name got -exec mv {} got/ \;)
diff -r "$tmp/expect" "$tmp/got" && echo "install.sh payload OK"
bash -n install.sh uninstall.sh
for f in files/bin/*; do bash -n "$f"; done
node --check files/server.js && node --check files/proxy.js && node --check files/cdp-close.js
echo "syntax OK"
