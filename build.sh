#!/bin/sh
# agy UI 构建：Gradle 9.6 在这个 chroot 里需要 "/" 自己也挂成一个 mount，
# 否则 FileSystemServices 报 "Mount point not found"。做法是进私有 mount namespace 后
# mount --bind / /，不影响外面。
set -e
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-arm64
export ANDROID_HOME=/workspace/android-sdk
export ANDROID_SDK_ROOT=/workspace/android-sdk
exec unshare -m --propagation unchanged -- /bin/sh -c '
  mount --bind / / >/dev/null 2>&1 || true
  cd /workspace/agyapp
  exec /opt/gradle-9.6.0/bin/gradle "$@"' sh "$@"
