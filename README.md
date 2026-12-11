# agyapp

在 Android 上运行 Google Antigravity（agy）CLI 的原生客户端：原生 Compose 界面、会话管理、插件市场、双运行时（Root / 免 Root）。

> 说明：本项目是客户端外壳，**不包含** Antigravity CLI 本体与任何 Google 上游二进制，运行时按需从官方地址下载。

## 功能

- **原生 UI**：Compose + [COUI](https://github.com/itoseo/COUI-Kit) 设计规范
- **多会话**：ACP 常驻进程承载多个会话，可切换/分支/归档
- **插件市场**：读取官方 marketplace 清单，一键下载安装、授权、启停
- **双运行时环境**：
  - **Root**：`/data/local/tmp/agy`，命令经 `su` 执行，全功能
  - **免 Root**：应用私有沙箱，不调用 `su`；执行 agent 二进制依赖 [Shizuku](https://shizuku.rikka.app/)
- **日志脱敏 / 原子写入 / 防管道死锁**等工程细节

## 构建

需要一个安装了 Android SDK 的 Linux/macOS 环境。

```bash
# 1. 准备 local.properties
echo "sdk.dir=/path/to/Android/Sdk" > local.properties

# 2. 构建
./build.sh assembleDebug   # 调试包
./build.sh assembleFast    # 性能包（debuggable=false，体积更小）
```

产物在 `app/build/outputs/apk/<variant>/`。

`build.sh` 会自动探测 `JAVA_HOME` / `ANDROID_HOME` / `gradle`，也可用环境变量覆盖。

### 签名

仓库内**不含任何 keystore**。默认回落到 debug 签名，可直接构建。

要发布自己的包，提供以下环境变量：

```bash
export AGY_KEYSTORE=/path/to/your.jks
export AGY_KEYSTORE_PASSWORD=****
export AGY_KEY_ALIAS=****
export AGY_KEY_PASSWORD=****
```

### 依赖 COUI

若同级目录存在 `../COUI-Kit` 源码，会复合构建；否则使用 Maven 制品 `io.github.itoseo:coui`。

## 运行时准备

首次使用需下载 Antigravity 原生运行时（约 33 MB，解压后约 242 MB），在应用引导页或设置中触发。

- **Root 模式**：下载到 `/data/local/tmp/agy`
- **免 Root 模式**：下载到应用私有目录，执行需要 Shizuku 已启动并已授权

## 已知限制

- 免 Root 执行依赖 Shizuku 常驻；设备重启后需重新启动 Shizuku
- 两种运行时环境的登录态相互独立

## License

[Apache-2.0](LICENSE)
