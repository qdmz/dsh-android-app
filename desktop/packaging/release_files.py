#!/usr/bin/env python3
"""桌面版 Release 附件整理：SHA256SUMS.txt、desktop-latest.json、release-body.md（只取本版一段 CHANGELOG）。

用法：release_files.py <tag> <version> <dist目录> <CHANGELOG.md>
"""
import datetime
import hashlib
import json
import pathlib
import re
import sys

tag, version, dist, changelog = sys.argv[1], sys.argv[2], pathlib.Path(sys.argv[3]), pathlib.Path(sys.argv[4])
files = sorted(p for p in dist.iterdir() if p.is_file() and p.name not in ("SHA256SUMS.txt", "desktop-latest.json", "release-body.md"))
sums = []
assets = []
for p in files:
    h = hashlib.sha256(p.read_bytes()).hexdigest()
    sums.append(f"{h}  {p.name}")
    assets.append({"name": p.name, "size": p.stat().st_size, "sha256": h})
(dist / "SHA256SUMS.txt").write_text("\n".join(sums) + "\n", encoding="utf-8")

full = changelog.read_text(encoding="utf-8") if changelog.exists() else ""
parts = re.split(r"(?m)^(?=## )", full)
section = next((x for x in parts if x.startswith("## ") and version in x.splitlines()[0]), None)
if section is None:
    sys.exit(f"CHANGELOG 里没有 {version} 的段落（标题行需含版本号）")
section = section.strip() + "\n"
(dist / "release-body.md").write_text(section, encoding="utf-8")

published = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
data = {"tag": tag, "version": version, "notes": section, "publishedAt": published, "assets": assets}
(dist / "desktop-latest.json").write_text(json.dumps(data, ensure_ascii=False, indent=1), encoding="utf-8")
print("assets:", ", ".join(a["name"] for a in assets))
