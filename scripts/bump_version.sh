#!/usr/bin/env bash
# 一键升版本：改 versionCode / versionName，生成更新日志草稿，做基本校验。
#
#   sh scripts/bump_version.sh 0.2.8         改版本号 + 生成日志草稿（不提交）
#   sh scripts/bump_version.sh 0.2.8 --commit 改完顺手 commit
#
# 配合 scripts/release.sh 使用：bump_version -> 检查草稿 -> release.sh vX.Y.Z
set -euo pipefail

NEW="${1:-}"
if [ -z "$NEW" ]; then
    echo "用法: sh scripts/bump_version.sh <版本号，如 0.2.8> [--commit]" >&2
    exit 1
fi
COMMIT=0
for a in "$@"; do
    [ "$a" = "$1" ] && continue
    case "$a" in
        --commit) COMMIT=1 ;;
        *) echo "未知参数: $a" >&2; exit 1 ;;
    esac
done

case "$NEW" in
    v*) NEW="${NEW#v}" ;;
esac
if ! printf '%s' "$NEW" | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+$'; then
    echo "版本号要形如 0.2.8" >&2
    exit 1
fi

cd "$(dirname "$0")/.."
GRADLE=app/build.gradle.kts

OLD_CODE="$(grep -E 'versionCode *= ' "$GRADLE" | head -1 | grep -oE '[0-9]+')"
OLD_NAME="$(grep -E 'versionName *= ' "$GRADLE" | head -1 | sed -E 's/.*"([^"]+)".*/\1/')"
if [ -z "$OLD_CODE" ] || [ -z "$OLD_NAME" ]; then
    echo "读不到 $GRADLE 里的 versionCode / versionName" >&2
    exit 1
fi
if [ "$OLD_NAME" = "$NEW" ]; then
    echo "已经是 $NEW 了" >&2
    exit 1
fi

NEW_CODE=$((OLD_CODE + 1))
sed -i -E "s/versionCode *= *[0-9]+/versionCode = $NEW_CODE/" "$GRADLE"
sed -i -E "s/versionName *= *\"[^\"]+\"/versionName = \"$NEW\"/" "$GRADLE"

echo "版本号: $OLD_NAME ($OLD_CODE) -> $NEW ($NEW_CODE)"

# 更新日志草稿：已存在就保留人工版本
NOTES=".github/release-notes-v$NEW.md"
if [ -f "$NOTES" ]; then
    echo "==> $NOTES 已存在，保留不覆盖"
else
    echo "==> 生成更新日志草稿 $NOTES"
    python3 scripts/release_notes.py "v$NEW"
fi

# 基本校验
grep -q "versionCode = $NEW_CODE" "$GRADLE" || { echo "versionCode 写入失败" >&2; exit 1; }
grep -q "versionName = \"$NEW\"" "$GRADLE" || { echo "versionName 写入失败" >&2; exit 1; }
echo "校验通过："
grep -nE 'versionCode|versionName' "$GRADLE" | head -4

if [ "$COMMIT" = "1" ]; then
    git add "$GRADLE" "$NOTES"
    git commit -m "release: v$NEW"
    echo "已提交: release: v$NEW"
fi

echo
echo "下一步：检查 $NOTES 后执行  sh scripts/release.sh v$NEW"
