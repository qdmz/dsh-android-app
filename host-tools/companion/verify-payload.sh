#!/bin/bash
# CI：install.sh 内嵌内容、plugin/hub 与源文件一致 + 语法检查（不一致时运行 build.sh）
set -euo pipefail
cd "$(dirname "$0")"
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/got" "$tmp/exp/bin"
awk '/^read -r -d .. DSH_PAYLOAD <</{f=1;next} /^__DSH_PAYLOAD__$/{f=0} f' install.sh | base64 -d | tar -xz -C "$tmp/got"
cp -r hub "$tmp/exp/hub"; cp files/bin/* "$tmp/exp/bin/"; cp uninstall.sh "$tmp/exp/"; cp ../server-browser/install.sh "$tmp/exp/server-browser-install.sh"
find "$tmp" -name __pycache__ -prune -exec rm -rf {} +
diff -r "$tmp/exp" "$tmp/got" && echo "install.sh payload OK"
diff -r -x __pycache__ hub plugin/hub && echo "plugin/hub in sync"
bash -n install.sh uninstall.sh files/bin/dsh-companion
for f in hub/companion.cjs hub/lib/*.cjs plugin/lib/index.js; do node --check "$f"; done
python3 -c "import ast,sys; ast.parse(open('hub/lib/dsh_pty_helper.py').read())"
echo "syntax OK"
