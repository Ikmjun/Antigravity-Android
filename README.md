# agyapp

在 Android 上运行 Google Antigravity（agy）CLI 的原生客户端：原生 Compose 界面、会话管理、插件市场、双运行时（Root / 免 Root）。

> 说明：本项目是客户端外壳，**不包含** Antigravity CLI 本体与任何 Google 上游二进制，运行时按需从官方地址下载。

## 功能

- **原生 UI**：Compose + [COUI](https://github.com/itoseo/COUI-Kit) 设计规范，全局视差转场
- **多会话**：ACP 常驻进程承载多个会话，可切换／分支／归档；回到前台自动预热 ACP，草稿离开即存
- **模型选择**：Antigravity 全家族模型与推理档位（Low / Medium / High / Extra），Orchestrator 双模型（Planner + Executor）配置
- **工具调用轨迹**：中文化时间线、连续同类步骤折叠、执行中自动收起到「已执行 N 步」头卡
- **Markdown 渲染**：代码高亮、表格、引用，以及原生 Compose 数学公式（分数、根号、上下标、符号表）
- **后台虚拟屏 + 实时预览悬浮窗**：agent 可在后台虚拟屏操作手机，不占用物理主屏；悬浮窗可展开／贴边收起，任务结束自动释放
- **定时任务**：全屏任务页，精确闹钟触发后由后台会话执行，支持一次性／每天／每周／间隔调度与多种投递方式
- **长期记忆库**：核心记忆每轮自动注入，可配置容量与字数预算、分类标签与在线编辑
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
- **部分 Google Workspace 插件无法授权**（见下一节）

## 关于 Gmail / Drive 等 Google 插件

插件市场里的 **gmail、gdocs、gdrive、gsheets、gslides** 这 5 个插件，在第三方客户端上**无法完成授权**，点授权会看到 Google 返回：

```
Unregistered scope(s): ...
403: restricted_client
```

### 原因

这些插件申请的 `gmail.*` 与 `drive` 权限属于 Google 的 **Restricted Scopes（受限作用域）**。要用这类权限，开发者必须：

1. 使用自己注册的 OAuth 客户端（不能用官方客户端的）
2. 通过 Google 指定的第三方安全评估（CASA），费用高、有年审

Antigravity 官方客户端没有做这件事，所以它申请这组权限时会被 Google 直接拒绝。**这与设备、网络、代理、DNS 都无关**，换平台也不会好——实测 Android / macOS / Windows 三个平台的插件 CLI 使用的是同一个 OAuth 客户端 ID。

### 影响范围

| 插件 | 能否使用 | 原因 |
|---|---|---|
| **gcalendar** Google 日历 | ✅ 可以 | 权限不属于受限范围 |
| gmail | ❌ 无法授权 | `gmail.*` 受限 |
| gdocs / gdrive / gsheets / gslides | ❌ 无法授权 | 依赖 `drive` 受限权限 |
| 其余非 Google 插件 | ✅ 一般可用 | 不涉及受限权限 |

App 的插件页会自动检测并标注这三档状态（可用 / 待授权 / 无法授权），遇到受限权限的插件会直接说明原因，**不会让人反复去点授权**。

### 想用 Gmail 怎么办

- 手机上直接使用 Gmail 官方 App
- 或者通过 Zapier 这类托管 MCP 插件间接操作邮件（授权由 Zapier 完成，它已通过 Google 审核）
- 自己建 Google 项目走测试模式也可以，但只适合个人使用，测试令牌会定期失效

> 换言之：**这是 Google 的政策限制，不是本 App 的缺陷，也无法在客户端侧绕过。**

## 致谢

- **[Mangi-11](https://github.com/Mangi-11)** 与 **Eta** 项目：[Mangi-11/Eta](https://github.com/Mangi-11/Eta)（GPL-3.0）  
  本应用的虚拟屏控制、定时任务与触感反馈等部分代码移植自 Eta，感谢作者的开源与出色工作。

  <a href="https://github.com/Mangi-11/Eta"><img src="https://github.com/Mangi-11.png" width="72" height="72" alt="Mangi-11" /></a>

- **DroidGravity**（[dharshan-X/droidgravity](https://github.com/dharshan-X/droidgravity)）：`Utils.kt` 部分实现与 resolv.conf 重定向思路
- **COUI-Kit**（[itoseo/COUI-Kit](https://github.com/itoseo/COUI-Kit)）：界面组件库

完整第三方组件与许可证见 [NOTICE](NOTICE) 与 [OSS_LICENSES.md](OSS_LICENSES.md)。

## License

[GPL-3.0](LICENSE)
