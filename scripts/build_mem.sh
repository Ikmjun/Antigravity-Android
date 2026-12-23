#!/usr/bin/env bash
# 构建助手：为内存紧张的小内存手机做的封装。
#
#   sh scripts/build_mem.sh            构建 debug 包（默认增量），构建完自动停 daemon
#   sh scripts/build_mem.sh clean      先清缓存再构建
#   sh scripts/build_mem.sh keep       构建完保留 daemon（连续多次构建时用，省一分钟冷启动）
#   sh scripts/build_mem.sh selfdev    构建「自改版」：包名 com.agyapp.client.selfdev，可与主版共存（Codex 自改测试用）
#   sh scripts/build_mem.sh fast       构建性能包（debuggable=false）
#   sh scripts/build_mem.sh dev        开发包（不压缩，构建更快）
#   sh scripts/build_mem.sh selfdev-keep / fast-keep 同上但保留 daemon
#
# 为什么需要它：
#   1. 这台机器 15 GB 内存，系统 Swap 常年在 6 GB，构建峰值再加 3 GB 就会触发
#      系统杀后台进程（表现为桌面/系统界面重载）。构建前先回收残留进程能避开。
#   2. Gradle daemon 常驻约 1.6 GB、Kotlin 编译 daemon 常驻约 650 MB，
#      两个加起来 2.3 GB。长时间不构建时就是白占内存，会挤压别的 App
#      （FoldAgy 的会话被系统内存回收挂起，表现成"自动暂停"）。
#      所以默认"构建完就停"；只有明确要连续构建时才用 keep 保留。
set -eu
cd "$(dirname "$0")/.."

MODE="${1:-}"

echo "==> 构建前：回收僵尸编译子进程"
ps -ef 2>/dev/null | grep -E "[G]radleWorkerMain" | awk '{print $2}' | while read -r p; do
    kill -9 "$p" 2>/dev/null || true
done
sleep 1

FREE_BEFORE=$(free -m | awk '/^Mem:/{print $7}')
echo "    可用内存：${FREE_BEFORE} MB"

TASK="assembleDebug"
APK="app/build/outputs/apk/debug/app-debug.apk"
case "$MODE" in
    clean) TASK="clean assembleDebug" ;;
    selfdev*)
        # 「自改版」：包名 com.agyapp.client.selfdev，给正在跑的 Codex 自改测试用（装它不会杀掉主版）
        TASK="assembleSelfdev"
        APK="app/build/outputs/apk/selfdev/app-selfdev.apk"
        ;;
    fast*) TASK="assembleFast"; APK="app/build/outputs/apk/fast/app-fast.apk" ;;
    dev*) TASK="assembleDev"; APK="app/build/outputs/apk/dev/app-dev.apk" ;;
esac
KEEP=0
case "$MODE" in *keep) KEEP=1 ;; esac

echo "==> 开始构建（$TASK）"
# 硬限制（防止构建把手机吃满）：
#  - taskset 只用后 4 个核（0-3 留给前台 UI/系统）；CPU 不够 6 个时退化为后 2 核
#  - nice 19 + ionice idle：所有子进程（Gradle daemon、Kotlin daemon、aapt2）继承
#  - JVM 侧 ActiveProcessorCount=2 / workers.max=2（见 gradle.properties），Kotlin 只开 2 条编译线程
LOWPRI=""
command -v nice >/dev/null 2>&1 && LOWPRI="nice -n 19"
if command -v ionice >/dev/null 2>&1; then
    ionice -c 3 true 2>/dev/null && LOWPRI="$LOWPRI ionice -c 3"
fi
if command -v taskset >/dev/null 2>&1; then
    NC=$(nproc 2>/dev/null || echo 8)
    if [ "$NC" -ge 6 ]; then
        LOWPRI="$LOWPRI taskset -c 4-$((NC - 1))"
    elif [ "$NC" -ge 4 ]; then
        LOWPRI="$LOWPRI taskset -c 2-$((NC - 1))"
    fi
fi
echo "    限制：$LOWPRI --max-workers=2"
START=$(date +%s)
$LOWPRI sh build.sh --offline --max-workers=2 $TASK 2>&1 | grep -E "^e: |error:|BUILD|warning: " || true
END=$(date +%s)
echo "==> 耗时 $((END - START)) 秒"

if [ -f "$APK" ]; then
    echo "    产物：$APK ($(du -h "$APK" | cut -f1))"
fi

# --- 构建结束：默认停掉 daemon 回收内存 ---
if [ "$KEEP" = "0" ]; then
    echo "==> 停止 Gradle / Kotlin daemon，回收常驻内存"
    ( sh build.sh --offline --stop >/dev/null 2>&1 || true )
    # --stop 只管 Gradle daemon；Kotlin 编译 daemon 是它带起来的独立 JVM，要单独收
    ps -ef 2>/dev/null | grep -E "[K]otlinCompileDaemon" | awk '{print $2}' | while read -r p; do
        kill -9 "$p" 2>/dev/null || true
    done
    sleep 2
else
    echo "==> keep 模式：保留 daemon（Gradle ~1.6G + Kotlin ~650M 会常驻）"
fi

FREE_AFTER=$(free -m | awk '/^Mem:/{print $7}')
echo "    结束后可用内存：${FREE_AFTER} MB"
