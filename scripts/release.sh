#!/usr/bin/env bash
# 发版助手：生成更新日志草稿 → 打 tag → 推送（推送后 CI 自动构建并发布 Release）
#
#   sh scripts/release.sh v0.2.2             交互确认后打 tag 并推送
#   sh scripts/release.sh v0.2.2 --dry-run   只生成日志草稿，不碰 git
#   sh scripts/release.sh v0.2.2 --yes       跳过确认
#   sh scripts/release.sh v0.2.2 --force     覆盖已存在的草稿（会丢人工改写，慎用）
#
# 前提：工作区干净、已登录远端。推送需要凭据（token），没配会在这里停住并提示。
set -eu

TAG="${1:-}"
shift || true
MODE=""
FORCE=""
for arg in "$@"; do
    case "$arg" in
        --force)   FORCE=1 ;;
        --dry-run) MODE="--dry-run" ;;
        --yes)     MODE="--yes" ;;
        *) echo "未知参数: $arg" >&2; exit 1 ;;
    esac
done
if [ -z "$TAG" ]; then
    echo "用法: sh scripts/release.sh v0.2.2 [--dry-run|--yes]" >&2
    exit 1
fi

case "$TAG" in
    v*) ;;
    *) echo "版本号要以 v 开头，例如 v0.2.2" >&2; exit 1 ;;
esac

cd "$(dirname "$0")/.."

# 1) 已有的 tag 不能重复用
if git rev-parse -q --verify "refs/tags/$TAG" >/dev/null; then
    echo "tag $TAG 已存在。要重发请先删除：git tag -d $TAG && git push origin :refs/tags/$TAG" >&2
    exit 1
fi

# 2) 工作区要干净，否则打出来的 tag 对不上内容
if [ -n "$(git status --porcelain)" ] && [ "$MODE" != "--dry-run" ]; then
    echo "工作区有未提交的改动，先提交再来：" >&2
    git status --short >&2
    exit 1
fi

# 3) 生成草稿。已存在就不动它 —— 人工改过的版本不能被机器覆盖掉
NOTES=".github/release-notes-$TAG.md"
if [ -f "$NOTES" ] && [ -z "$FORCE" ]; then
    echo "==> $NOTES 已存在，保留人工版本（要重新生成请加 --force）"
else
    echo "==> 生成更新日志 $NOTES"
    python3 scripts/release_notes.py "$TAG"
fi

if [ "$MODE" = "--dry-run" ]; then
    echo
    echo "==> dry-run 模式：草稿已生成，未打 tag。"
    echo "    改完草稿后执行：sh scripts/release.sh $TAG"
    exit 0
fi

# 4) 草稿要跟着一起提交，CI 才能读到
git add "$NOTES"
if git diff --cached --quiet; then
    echo "==> 日志无变化，跳过提交"
else
    git commit -m "docs: 更新日志 $TAG"
fi

# 5) 确认
echo
echo "即将执行："
echo "  git tag -a $TAG -m \"$TAG\""
echo "  git push origin HEAD"
echo "  git push origin $TAG"
echo
if [ "$MODE" != "--yes" ]; then
    printf "确认？[y/N] "
    read -r ans
    case "$ans" in
        y|Y|yes|YES) ;;
        *) echo "已取消（tag 未创建，日志草稿保留）"; exit 0 ;;
    esac
fi

# 6) 打 tag 并推送 —— CI 收到 tag 后自动构建 + 发布 Release
git tag -a "$TAG" -m "$TAG"
git push origin HEAD
git push origin "$TAG"

echo
echo "==> 已推送 $TAG"
echo "    CI 进度：https://github.com/Ikmjun/Antigravity-Android/actions"
echo "    发布页 ：https://github.com/Ikmjun/Antigravity-Android/releases/tag/$TAG"