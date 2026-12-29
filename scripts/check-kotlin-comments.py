#!/usr/bin/env python3
"""Kotlin 嵌套注释检查（不需要 JDK，几毫秒跑完）。

Kotlin 的块注释可以嵌套：注释里写了 `/*`（如 "snapshots/*"、"~/.ssh/*"、"*/*"）
就会开一层新注释，后面的 `*/` 只关掉内层，整文件剩下的代码都被当成注释，
编译报 "Unclosed comment"。v1.1.13 / v1.1.15 / v1.1.17 三次 CI 失败都是它。

用法：python3 scripts/check-kotlin-comments.py [目录…]（默认 app/src 与 core/src）
发现问题退出码 1，并指出注释开头所在行与注释里的 `/*` 位置。
"""
import os
import sys


def scan(path):
    src = open(path, encoding="utf-8").read()
    i, n, line = 0, len(src), 1
    problems = []
    while i < n:
        c = src[i]
        if c == "\n":
            line += 1
            i += 1
        elif src.startswith("//", i):
            j = src.find("\n", i)
            i = n if j < 0 else j
        elif src.startswith('"""', i):
            j = src.find('"""', i + 3)
            j = n if j < 0 else j + 3
            while j < n and src[j] == '"':
                j += 1
            line += src.count("\n", i, j)
            i = j
        elif c == '"' or c == "'":
            j = i + 1
            while j < n and src[j] != c and src[j] != "\n":
                j += 2 if src[j] == "\\" else 1
            i = j + 1
        elif src.startswith("/*", i):
            start, depth, nested = line, 1, []
            i += 2
            while i < n and depth > 0:
                if src.startswith("/*", i):
                    depth += 1
                    nested.append(line)
                    i += 2
                elif src.startswith("*/", i):
                    depth -= 1
                    i += 2
                else:
                    if src[i] == "\n":
                        line += 1
                    i += 1
            if depth > 0:
                problems.append((start, nested))
                break
        else:
            i += 1
    return problems


def main(argv):
    roots = argv or ["app/src", "core/src"]
    bad = 0
    for root in roots:
        for dp, _, files in os.walk(root):
            for f in files:
                if not f.endswith((".kt", ".kts")):
                    continue
                p = os.path.join(dp, f)
                for start, nested in scan(p):
                    bad += 1
                    where = ", ".join(str(x) for x in nested[:5])
                    print(f"{p}:{start}: 块注释没有闭合——注释里第 {where} 行出现了 `/*`（Kotlin 会当成嵌套注释）。"
                          f"把注释里的 `/*` 改写（如 `snapshots/…`、`~/.ssh/<name>`）。")
    if bad:
        print(f"共 {bad} 处未闭合注释", file=sys.stderr)
        return 1
    print("kotlin comments OK")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
