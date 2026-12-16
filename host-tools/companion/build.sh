#!/bin/bash
# 1) 把 hub/ 同步进插件形态 plugin/hub/；2) 把 hub/、files/bin、uninstall.sh、server-browser/install.sh
#    打包成 base64 tar.gz 内嵌到 install.sh（单文件即可 curl | bash）。改了任何文件后运行：bash host-tools/companion/build.sh
set -euo pipefail
cd "$(dirname "$0")"
rm -rf plugin/hub; mkdir -p plugin/hub; cp -r hub/. plugin/hub/; find plugin/hub -name __pycache__ -prune -exec rm -rf {} +
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/p/bin"; cp -r hub "$tmp/p/hub"; cp files/bin/* "$tmp/p/bin/"; cp uninstall.sh "$tmp/p/"; cp ../server-browser/install.sh "$tmp/p/server-browser-install.sh"
find "$tmp/p" -name __pycache__ -prune -exec rm -rf {} +
tar --sort=name --mtime='2026-01-01 00:00Z' --owner=0 --group=0 --numeric-owner -C "$tmp/p" -cf - . | gzip -n -9 | base64 -w 76 > "$tmp/payload.b64"
python3 - "$tmp/payload.b64" <<'PY'
import sys
b64 = open(sys.argv[1]).read().rstrip('\n')
s = open('install.sh').read()
start = "read -r -d '' DSH_PAYLOAD <<'__DSH_PAYLOAD__' || true\n"
i = s.index(start) + len(start); j = s.index('__DSH_PAYLOAD__\n', i)
s = s[:i] + b64 + '\n' + s[j:]
open('install.sh', 'w').write(s)
PY
echo "install.sh: $(wc -c < install.sh) bytes"
