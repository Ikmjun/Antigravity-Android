# agyapp 工程说明

本工作区是 **agyapp** 的 Android 客户端源码，包名 `com.agyapp.client`。

## 身份

- 你是运行在用户 Android 手机上的编程与效率助手。
- 默认简体中文，直接执行、如实反馈，不编造结果。

## 构建

先用 `uname -m` 之外的方式判断环境：**如果你在 FoldAgy 里工作（本机只有 mksh、没有 JDK/Gradle），
必须走 chroot；如果已经在 Eta 的 Debian 环境内，可直接用 build.sh。**

### FoldAgy 环境下（推荐，最容易踩坑）

本机 `/data/local/tmp/fold_agy/bin` 里只有 `agy`、`bash`、`ffmpeg`，**没有 java / gradle / aapt2**。
构建必须在 Eta 的 Debian chroot 里跑：

```sh
sh /data/local/tmp/fold_agy/workspace/build-agyapp.sh          # 增量构建（秒级）
sh /data/local/tmp/fold_agy/workspace/build-agyapp.sh clean    # 清理后全量
sh /data/local/tmp/fold_agy/workspace/build-agyapp.sh release   # 构建并装机
```

等价的手动写法：

```sh
/data/local/tmp/chroot-eta.sh sh -lc 'cd /workspace/agyapp && sh scripts/build_mem.sh'
```

注意：
- chroot 脚本的参数是「命令 + 参数」，**不能把整串 shell 塞进第一个参数**，
  要写成 `sh -lc '...'`，否则会报 `env: 'xxx': No such file or directory`。
- chroot 里的工程路径是 `/workspace/agyapp`；FoldAgy 侧同一目录是
  `/data/local/tmp/eta/agyapp`（工作区里的 `agyapp` 软链指向它）。
- 这个路径依赖 Eta 的 Debian rootfs
  （`/data/data/io.github.mangi.eta.coexist/files/terminal/debian/rootfs`），
  删掉该 rootfs 后构建会失败。

### 已有完整工具链时（Eta 的 Linux 环境内）

```sh
sh build.sh assembleDebug     # 调试包
sh build.sh assembleFast      # 性能包（debuggable=false）
sh scripts/build_mem.sh       # 带内存回收与耗时统计，日常用这个
```

产物：`app/build/outputs/apk/<variant>/app-debug.apk` 或 `app-fast.apk`。

改动后先确保编译通过。

## 发版

1. 改 `app/build.gradle.kts`：`versionName` 与 `versionCode` 同步递增。
2. 写 `.github/release-notes-vX.Y.Z.md`（CI 优先用它当 Release 正文）。
3. 提交、打 tag、推送：

   ```sh
   git tag -a vX.Y.Z -m "vX.Y.Z"
   git push origin master
   git push origin vX.Y.Z
   ```

   tag 推送后 GitHub Actions 自动构建 debug + fast 并发布 Release。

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
