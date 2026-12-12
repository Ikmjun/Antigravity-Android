#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
发版更新日志生成器。

用法：
    python3 scripts/release_notes.py            # 预览下一个版本（相对最近 tag 的变化）
    python3 scripts/release_notes.py v0.2.2     # 指定版本号，写出 .github/release-notes-v0.2.2.md
    python3 scripts/release_notes.py v0.2.2 --print   # 只打印，不写文件

设计要点：
  * 分类按 commit 的 Conventional Commits 前缀（feat/fix/perf/refactor/docs/build/ci/test/chore），
    没有前缀的归到「其他」。
  * 面向用户的输出里**不出现** commit 哈希和英文前缀，只留一句话说明；末尾附「完整变更」给开发者。
  * CI 在 tag 触发时调用同一个脚本（--print 模式），保证本地与发布页内容一致。
"""

import argparse
import os
import re
import subprocess
import sys

# 分类：(内部 key, 显示标题, 匹配的前缀)
CATEGORIES = [
    ("feat", "新增", ["feat", "feature"]),
    ("fix", "修复", ["fix", "bugfix", "hotfix"]),
    ("perf", "性能", ["perf"]),
    ("refactor", "重构", ["refactor"]),
    ("docs", "文档", ["docs"]),
    ("build", "构建", ["build"]),
    ("ci", "持续集成", ["ci"]),
    ("test", "测试", ["test"]),
]

# 只对开发者展示的类别（不占「面向用户」的位置）
DEV_ONLY = {"ci", "test", "build", "chore"}

CONVENTIONAL = re.compile(
    r"^(?P<type>[a-zA-Z]+)(?:\((?P<scope>[^)]*)\))?(?P<breaking>!)?:\s*(?P<subject>.+)$"
)

# CI 专用：这些提交影响的是仓库本身，不进用户日志
CI_SKIP_PATTERNS = [
    re.compile(r"^Merge "),
    re.compile(r"^Revert "),
]


def run_git(*args):
    out = subprocess.run(
        ["git"] + list(args),
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
    )
    if out.returncode != 0:
        sys.stderr.write(out.stderr)
        raise SystemExit(out.returncode)
    return out.stdout.strip()


def last_tag():
    tags = run_git("tag", "-l", "--sort=-v:refname").splitlines()
    return tags[0] if tags else None


def commits_between(base, head="HEAD"):
    """
    取出 base..head 的提交。用 \x1f 分隔字段、\x1e 分隔记录，避免正文里的换行干扰。
    """
    spec = "{}..{}".format(base, head) if base else head
    raw = run_git(
        "log", spec, "--no-merges", "--reverse",
        "--format=%H%x1f%s%x1f%b%x1e",
    )
    result = []
    for rec in raw.split("\x1e"):
        rec = rec.strip("\n")
        if not rec:
            continue
        parts = rec.split("\x1f")
        if len(parts) < 3:
            continue
        sha, subject, body = parts[0], parts[1], parts[2]
        result.append({"sha": sha, "subject": subject, "body": body})
    return result


def classify(commit):
    """把一条提交归到某个类别，返回 (key, 作用域, 一句话)。"""
    subject = commit["subject"].strip()

    for pat in CI_SKIP_PATTERNS:
        if pat.match(subject):
            return None

    m = CONVENTIONAL.match(subject)
    if m:
        ctype = m.group("type").lower()
        scope = (m.group("scope") or "").strip()
        text = m.group("subject").strip()
        for key, _title, prefixes in CATEGORIES:
            if ctype in prefixes:
                return key, scope, text
        # 未知前缀（chore 等）：只有明确是 chore 才跳过，否则归「其他」
        return "other", scope, "%s: %s" % (ctype, text)

    return "other", "", subject


def is_breaking(commit):
    subject = commit["subject"]
    if CONVENTIONAL.match(subject) and CONVENTIONAL.match(subject).group("breaking"):
        return True
    return "BREAKING CHANGE" in commit["body"]


def collect(base):
    grouped = {key: [] for key, _t, _p in CATEGORIES}
    grouped["other"] = []
    breaking = []

    for c in commits_between(base):
        got = classify(c)
        if got is None:
            continue
        key, scope, text = got
        grouped.setdefault(key, []).append((scope, text, c["sha"]))
        if is_breaking(c):
            breaking.append(text)

    return grouped, breaking


def user_section(grouped):
    """面向用户的部分：只保留有内容的类别，跳过纯开发类。"""
    order = ["feat", "fix", "perf", "refactor", "docs", "other"]
    titles = dict((k, t) for k, t, _p in CATEGORIES)
    titles["other"] = "其他"

    lines = []
    for key in order:
        items = grouped.get(key) or []
        if not items:
            continue
        # 纯开发类的变更不放进用户日志
        if key in DEV_ONLY:
            continue
        lines.append("### " + titles[key])
        for scope, text, _sha in items:
            prefix = "**%s**：" % scope if scope else ""
            lines.append("- " + prefix + text)
        lines.append("")
    return lines


def dev_section(grouped):
    """开发者附录：全部提交，带短哈希。"""
    order = [k for k, _t, _p in CATEGORIES] + ["other"]
    titles = dict((k, t) for k, t, _p in CATEGORIES)
    titles["other"] = "其他"

    lines = []
    for key in order:
        items = grouped.get(key) or []
        if not items:
            continue
        lines.append("<details><summary>%s（%d）</summary>" % (titles[key], len(items)))
        lines.append("")
        for scope, text, sha in items:
            prefix = "(%s) " % scope if scope else ""
            lines.append("- %s%s — `%s`" % (prefix, text, sha[:7]))
        lines.append("")
        lines.append("</details>")
        lines.append("")
    return lines


HEADER = """## agyapp {ver}

Android 端 Google Antigravity CLI 原生客户端。

### 下载哪个？

| 文件 | 大小 | 说明 |
|---|---|---|
| **`app-fast.apk`** ⭐ **推荐** | ~12 MB | 正式使用选这个，体积小、更流畅 |
| `app-debug.apk` | ~24 MB | 调试包，仅供排查问题 |
| `SHA256SUMS.txt` | — | 校验和 |

> ⚠️ 两个包均使用 **Android Debug 证书**签名，仅供测试，请勿用于正式分发。

### 使用前提

- 首次启动需下载 Antigravity 运行时（约 33 MB，解压后 ~242 MB）
- **免 Root 模式必须先装 [Shizuku](https://shizuku.rikka.app/) 并保持运行**，否则 agent 无法启动
- Root 模式无此要求

"""


def build_notes(ver, grouped):
    out = [HEADER.format(ver=ver)]
    body = user_section(grouped)
    if body:
        out.append("### 本版变化\n")
        out.extend(body)
    else:
        out.append("### 本版变化\n\n本版主要是内部改进。\n")

    dev = dev_section(grouped)
    if dev:
        out.append("---\n")
        out.append("### 完整变更（开发者）\n")
        out.extend(dev)

    return "\n".join(out).rstrip() + "\n"


def main():
    ap = argparse.ArgumentParser(description="生成发版更新日志")
    ap.add_argument("version", nargs="?", help="版本号，如 v0.2.2")
    ap.add_argument("--print", action="store_true", help="只打印，不写文件")
    ap.add_argument("--base", default=None,
                    help="指定基线 commit/tag；传 --base=- 表示从仓库起点开始（默认用最近 tag）")
    args = ap.parse_args()

    # --base 显式传 "-" 表示从仓库起点开始（首次发版用）
    if args.base == "-":
        base = None
    elif args.base:
        base = args.base
    else:
        base = last_tag()
    ver = args.version or ("下一个版本（预览）")

    if base:
        print("# 基线：%s" % base, file=sys.stderr)

    grouped, breaking = collect(base)
    notes = build_notes(ver, grouped)

    if breaking:
        notes = notes.replace(
            "### 本版变化\n",
            "### 本版变化\n\n> ⚠️ **不兼容变更**：" + "；".join(breaking) + "\n",
            1,
        )

    if args.print:
        sys.stdout.write(notes)
        return

    if not args.version:
        sys.stdout.write(notes)
        sys.stderr.write("\n（未指定版本号，以上内容仅预览；加 vX.Y.Z 才会写文件）\n")
        return

    path = os.path.join(".github", "release-notes-%s.md" % args.version)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        f.write(notes)
    print("已写入 %s" % path, file=sys.stderr)
    print(notes)


if __name__ == "__main__":
    main()