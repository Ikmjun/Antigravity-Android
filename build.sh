#!/usr/bin/env sh
# agy UI 构建脚本。
#
# 用法：
#   ./build.sh assembleDebug      # 常规调试包
#   ./build.sh assembleFast       # 性能包（debuggable=false）
#
# 可选环境变量（都有默认值，通常不用设）：
#   JAVA_HOME         JDK 路径；未设则用 PATH 里的 java
#   ANDROID_HOME      Android SDK 路径；未设则读 local.properties 的 sdk.dir，再退到 $HOME/Android/Sdk
#   GRADLE_BIN        gradle 可执行文件；未设则用 PATH 里的 gradle，再退到常见安装位置
#
# 说明：某些容器/chroot 里 Gradle 9.6 会报 "Mount point not found"，
# 需要在自己的 mount namespace 里把 / 再 bind 一次。该步骤失败不影响普通环境。
set -e

SCRIPT_DIR=$(cd "$(dirname "$0")" && pwd)

# --- JDK ---
if [ -z "${JAVA_HOME:-}" ]; then
  if [ -d /usr/lib/jvm/java-21-openjdk-arm64 ]; then
    JAVA_HOME=/usr/lib/jvm/java-21-openjdk-arm64
  elif command -v java >/dev/null 2>&1; then
    JAVA_HOME=$(dirname "$(dirname "$(readlink -f "$(command -v java)")")")
  fi
  export JAVA_HOME
fi

# --- Android SDK ---
if [ -z "${ANDROID_HOME:-}" ]; then
  if [ -f "$SCRIPT_DIR/local.properties" ]; then
    ANDROID_HOME=$(sed -n 's/^sdk\.dir=//p' "$SCRIPT_DIR/local.properties" | head -1)
  fi
  if [ -z "${ANDROID_HOME:-}" ] && [ -d "$HOME/Android/Sdk" ]; then
    ANDROID_HOME="$HOME/Android/Sdk"
  fi
fi
export ANDROID_HOME="${ANDROID_HOME:-}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"

# --- Gradle ---
if [ -z "${GRADLE_BIN:-}" ]; then
  if [ -x "$SCRIPT_DIR/gradlew" ]; then
    GRADLE_BIN="$SCRIPT_DIR/gradlew"
  elif command -v gradle >/dev/null 2>&1; then
    GRADLE_BIN=$(command -v gradle)
  else
    for cand in /opt/gradle-9.6.0/bin/gradle /opt/gradle-9.5.1/bin/gradle; do
      if [ -x "$cand" ]; then GRADLE_BIN="$cand"; break; fi
    done
  fi
fi
[ -n "${GRADLE_BIN:-}" ] || { echo "找不到 gradle：请安装 gradle 或设置 GRADLE_BIN" >&2; exit 1; }

# --- aapt2 覆盖（仅当本机 arm64 wrapper 存在时） ---
# 工程内 tools/bin/aapt2 是 arm64 wrapper（Termux aapt2 + 宿主 linker64/bionic 库）；
# x86-64 机器（CI、普通电脑）没有这个文件，就不传，让 AGP 使用 Maven 自带的 x86-64 aapt2。
if [ -x "$SCRIPT_DIR/tools/bin/aapt2" ]; then
  set -- "-Pandroid.aapt2FromMavenOverride=$SCRIPT_DIR/tools/bin/aapt2" "$@"
fi

# --- 独立 mount namespace 里再 bind 一次 /（部分容器/chroot 里 Gradle 9.6 会报 Mount point not found）---
# 没有 unshare 命令或不允许 unshare（普通电脑/macOS）时直接跑 gradle。
if command -v unshare >/dev/null 2>&1 && unshare -m true >/dev/null 2>&1; then
  exec unshare -m --propagation unchanged -- /bin/sh -c '
    mount --bind / / >/dev/null 2>&1 || true
    cd "$1" || exit 1
    shift
    exec "$@"' sh "$SCRIPT_DIR" "$GRADLE_BIN" "$@"
else
  cd "$SCRIPT_DIR" || exit 1
  exec "$GRADLE_BIN" "$@"
fi
