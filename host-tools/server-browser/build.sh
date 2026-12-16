#!/bin/bash
# 把 files/ 与 uninstall.sh 打包，以 base64 内嵌进 install.sh 末尾（单文件即可安装，含 curl | bash）。
# 改了 files/ 或 uninstall.sh 后运行：bash host-tools/server-browser/build.sh
set -euo pipefail
cd "$(dirname "$0")"
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/p"; cp -r files/. "$tmp/p/"; cp uninstall.sh "$tmp/p/"
rm -rf "$tmp/p/node_modules" "$tmp/p/package-lock.json"
# 固定时间戳/属主，内容不变则产物不变
tar --sort=name --mtime='2026-01-01 00:00Z' --owner=0 --group=0 --numeric-owner -C "$tmp/p" -cf - . | gzip -n -9 | base64 -w 76 > "$tmp/payload.b64"
python3 - "$tmp/payload.b64" <<'PY'
import sys, re
b64 = open(sys.argv[1]).read().rstrip('\n')
s = open('install.sh').read()
start = "read -r -d '' DSH_PAYLOAD <<'__DSH_PAYLOAD__' || true\n"
i = s.index(start) + len(start); j = s.index('__DSH_PAYLOAD__\n', i)
s = s[:i] + b64 + '\n' + s[j:]
open('install.sh', 'w').write(s)
PY
echo "install.sh: $(wc -c < install.sh) bytes, payload $(wc -c < "$tmp/payload.b64") bytes"
