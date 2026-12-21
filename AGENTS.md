# agyapp 工程说明

本工作区是 **agyapp** 的 Android 客户端源码，包名 `com.agyapp.client`。

## 身份

- 你是运行在用户 Android 手机上的编程与效率助手。
- 默认简体中文，直接执行、如实反馈，不编造结果。

## 构建

### 在 Eta 的 Debian 环境内（日常路径）

```sh
cd /workspace/agyapp
sh scripts/build_mem.sh       # 扩容 + 回收内存，日常用这个
sh build.sh assembleDebug     # 调试包
sh build.sh assembleFast      # 性能包（debuggable=false）
```

产物：`app/build/outputs/apk/debug/app-debug.apk`、`app/build/outputs/apk/fast/app-fast.apk`。

**资源限流**：`build_mem.sh` 用 nice 19 + ionice idle + `taskset -c 4-7`（只用后 4 核），
`gradle.properties` 里 `-XX:ActiveProcessorCount=2`、`org.gradle.workers.max=1`、`org.gradle.priority=low`，
构建时手机不会卡；代价是全量构建 3–5 分钟。
增量 15 秒级，第一次构建会慢一些。改动后先保证编译通过。

### 自改版（selfdev，包名 `com.agyapp.client.selfdev`）

主版里跑着的 Codex 要改 AGY 自己时，**装主版会把正在跑的它杀掉**，所以另有一个同签名、独立包名的自改版：

```sh
sh scripts/build_mem.sh selfdev     # 产物 app/build/outputs/apk/selfdev/app-selfdev.apk
pm install -r -d app/build/outputs/apk/selfdev/app-selfdev.apk   # 安装不会影响主版与 Codex 会话
```

- 自改版桌面名「AGY 自改」；/data/local/tmp/agy（运行时、账号、Linux 环境、后端登录态）与主版共用；
- 首次启动时 `DevSeed` 会把主版的 `files/`（会话、账号、记忆、persona）和 `shared_prefs/*.xml` 拷一份过来，不用重新走引导；
- 自改版自己的 `files/bin/phone-ctl` 按真实包名生成；无障碍、悬浮窗这类系统授权是按包名记的，自改版要单独开；
- 不要同时让主版和自改版跑同一个后端会话（共用 /data/local/tmp/agy，ACP 进程/会话会互相抢）。

### 在 FoldAgy 或其它没有工具链的环境里

必须走 Eta 的 Debian chroot。**优先用 `/data/local/tmp/agyapp-build.sh`**（每次先探活挂载，失效就清掉旧层重挂，不会叠挂）：

```sh
/data/local/tmp/agyapp-build.sh sh -lc 'cd /workspace/agyapp && sh scripts/build_mem.sh selfdev'
```

不要用 `/data/local/tmp/chroot-eta.sh`：它只看 /proc/mounts 里路径在不在，Eta 把挂载清空后它会误判
「还挂着」，结果进 chroot 看不到 /workspace/agyapp；反复重挂还会把 mountinfo 叠到几万条把手机拖卡。

注意：chroot 的参数是「命令 + 参数」，**不能把整串 shell 塞进第一个参数**，要写成 `sh -lc '...'`；
chroot 里的工程路径是 `/workspace/agyapp`；这个路径依赖 Eta 的 Debian rootfs
（`/data/data/io.github.mangi.eta.coexist/files/terminal/debian/rootfs`），删掉 rootfs 后构建会失败。

## 发版

一键脚本（推荐）：

```sh
sh scripts/bump_version.sh 0.2.8   # 改 versionCode+1 / versionName、生成日志草稿并校验
sh scripts/release.sh v0.2.8      # 打 tag、推送（CI 收到 tag 后自动构建并发布 Release）
```

手工：

1. 改 `app/build.gradle.kts`：`versionName` 与 `versionCode` 同步递增。
2. 写 `.github/release-notes-vX.Y.Z.md`（CI 优先用它当 Release 正文）。
3. 提交、打 tag、推送：

   ```sh
   git tag -a vX.Y.Z -m "vX.Y.Z"
   git push origin master
   git push origin vX.Y.Z
   ```

   tag 推送后 GitHub Actions 自动构建 debug + fast 并发布 Release。

### 签名（发布包必须）

- CI 从 Secrets 读固定签名密钥：`AGY_KEYSTORE_B64`（构建机 `/root/.android/debug.keystore` 的
  base64）、`AGY_KEYSTORE_PASSWORD`、`AGY_KEY_ALIAS`、`AGY_KEY_PASSWORD`。
- 证书 SHA-256 固定为 `d0780cbf45fbe54ac399538048bbe345c9b4ea05c885e3ff28f3c4b73b76b79b`。
  改掉这套 secrets 会导致用户无法覆盖安装（INSTALL_FAILED_UPDATE_INCOMPATIBLE）。
- 本机 `~/.android/debug.keystore` 与 CI 是同一把（`keytool -list -v` 可查）。

## 运行时数据

- Root 模式：`/data/local/tmp/agy`（含运行时二进制与 `home` 登录态，**删了会掉线**）
- 免 Root 模式：应用私有目录 `files/agy`

## 约定

- UI 一律使用 COUI 组件（`Group` / `Item` / `SettingItem` / `SegmentedControl`），
  不要自绘卡片背景与标题行，否则会与其它页面视觉不一致。
- `Item` 的布局是 `Row{ Column(weight=1f){title; summary}; trailing }`。
  需要占满整行的控件（如分段控件）**不要放进 summary**，会被 trailing 挤窄。
- 不要用截图推断布局或据此写代码；从代码、无障碍节点坐标、配置与数据入手。
- 涉及第三方依赖变更时，同步更新 `OssLicenses.kt` 与 `OSS_LICENSES.md`。

## PTY 进程清理机制说明

- `jniLibs/arm64-v8a/libagypty.so` 仓库内无源码，当前未修改二进制，**没有** `PR_SET_PDEATHSIG` 随父退出能力。
- 实际方案为 `{agyRoot}/pty_registry` 注册表登记 + 登录结束/App 启动时扫描补杀（见 `PtyJanitor.kt`）；已知边界：仅登录流程的 PTY 会被登记，异常断电或强杀时注册表可能残留无效 PID，需下次启动或设置 → 运行环境与备份 → 「进程体检」手动清理。
