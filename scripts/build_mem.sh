#!/usr/bin/env bash
# 构建助手：为内存紧张的小内存手机做的封装。
#
#   sh scripts/build_mem.sh            构建 debug 包（默认增量）
#   sh scripts/build_mem.sh clean      先清缓存再构建
#
# 为什么需要它：
#   1. 这台机器 15 GB 内存，系统 Swap 常年在 6 GB，构建峰值再加 3 GB 就会触发
#      系统杀后台进程（表现为桌面/系统界面重载）。构建前先回收残留进程能避开。
#   2. 保留 Gradle daemon 可以把「起 JVM + 加载依赖」的一分钟省掉，
#      后续构建只需 30~50 秒；但 daemon 会常驻，所以构建完可以选择停掉。
#
# 不加 --no-daemon：那会把每次构建都变成冷启动，固定多花一分钟。
set -eu
cd "$(dirname "$0")/.."

MODE="${1:-}"

echo "==> 构建前：只回收僵尸编译子进程，保留 Gradle daemon"
# 关键：不要杀 GradleDaemon / KotlinCompileDaemon。
# 留着它们才能复用 JVM 与依赖缓存，后续构建约 20 秒；杀掉就退回冷启动的两分钟。
ps -ef 2>/dev/null | grep -E "[G]radleWorkerMain" | awk '{print $2}' | while read -r p; do
    kill -9 "$p" 2>/dev/null || true
done
sleep 1

FREE_BEFORE=$(free -m | awk '/^Mem:/{print $7}')
echo "    可用内存：${FREE_BEFORE} MB"

TASK="assembleDebug"
if [ "$MODE" = "clean" ]; then
    TASK="clean assembleDebug"
fi

echo "==> 开始构建（$TASK）"
START=$(date +%s)
sh build.sh --offline $TASK 2>&1 | grep -E "^e: |error:|BUILD|warning: " || true
END=$(date +%s)
echo "==> 耗时 $((END - START)) 秒"

FREE_AFTER=$(free -m | awk '/^Mem:/{print $7}')
echo "    构建后可用内存：${FREE_AFTER} MB"

APK="app/build/outputs/apk/debug/app-debug.apk"
if [ -f "$APK" ]; then
    echo "    产物：$APK ($(du -h "$APK" | cut -f1))"
fi