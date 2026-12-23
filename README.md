# agyapp

在 Android 上运行 Google Antigravity（agy）CLI 的原生客户端：原生 Compose（COUI 设计规范）界面、多 AI 后端、生成式 UI 卡片、会话管理、插件市场、双运行时（Root / 免 Root）。

> 说明：本项目是客户端外壳，**不包含** Antigravity CLI 本体与任何 Google 上游二进制，运行时按需从官方地址下载。

## 功能

- **原生 UI**：Compose + [COUI](https://github.com/itoseo/COUI-Kit) 17.0.3 设计规范，全局视差转场；系统 SplashScreen 启动页（自适应矢量图标），保持到会话加载完再进主界面
- **多会话**：ACP 常驻进程承载多个会话，可切换／分支／归档；回到前台自动预热 ACP，草稿离开即存
- **模型选择**：Antigravity 全家族模型与推理档位（Low / Medium / High / Extra），Orchestrator 双模型（Planner + Executor）配置
- **生成式 UI 卡片**：` ```ui ` 围栏 JSON 协议，内置 30 种卡片（statistic / chart / table / comparison / timeline / form / workflow / bento / dashboard 等）原生渲染；支持收藏（收藏页、搜索、类型筛选、批量删除）、分享为图片、表单提交回传、全屏放大页；另有 callout / compare / sources 原生围栏
- **WebView 可视化卡片**：` ```webview ` 围栏内嵌 HTML 图表，ECharts / Chart.js 离线本地化（内置 assets），自动测高、深色/浅色主题适配、COUI 风格覆盖、嵌套滚动与放大页
- **多 AI 后端**：
  - 内置 **Antigravity CLI**（原 agy，默认）；
  - 6 个预设后端：**Codex / Claude Code / Gemini CLI / OpenCode / Qwen Code / Pi**，运行在 agy 的独立 Linux 环境（Ubuntu 24.04），在「设置 → AI 后端」按需一键安装、填 API Key 或浏览器登录；
  - **自定义 OpenAI 兼容**：填 Base URL / API Key / 模型名即直连 `/chat/completions`（流式），无需安装 CLI 或 Linux 环境（设置 → AI 后端 → 自定义 OpenAI 兼容，独立二级页）；
  - 每个后端独立 HOME、模型与额度互不影响；切换后端保留各自上下文；非 agy 后端同样可用 `phone-ctl` 与后台虚拟屏
- **Markdown 与数学公式**：代码高亮、表格（横向滚动）、引用，原生 Compose LaTeX 公式（分数、根号、上下标、符号表、`\boxed` 边框等）
- **工具调用轨迹**：中文化时间线、连续同类步骤折叠、执行中自动收起到「已执行 N 步」头卡
- **后台虚拟屏 + 实时预览悬浮窗**：agent 可在后台虚拟屏操作手机，不占用物理主屏；悬浮窗可展开／贴边收起，任务结束自动释放
- **内置终端**：Android Shell（root）与独立 Linux 容器切换，快捷命令、复制输出
- **定时任务**：全屏任务页，精确闹钟触发后由后台会话执行，支持一次性／每天／每周／间隔调度与多种投递方式
- **长期记忆库**：核心记忆每轮自动注入，可配置容量与字数预算、分类标签与在线编辑
- **插件市场**：读取官方 marketplace 清单，一键下载安装、授权、启停
- **更新**：设置 → 关于应用 可检查新版本、应用内下载 APK 并拉起系统安装器、查看更新说明；CLI 运行时更新在「AI 后端」页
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
./build.sh assembleDev     # 开发包（不混淆，构建快）
```

`scripts/build_mem.sh dev` 是低内存封装（本机 15GB 手机用）。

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

仓库内自带 COUI-Kit 源码（`COUI-Kit/`，17.0.3），`settings.gradle.kts` 优先用同级目录 `../COUI-Kit`（若有），否则用仓库内自带的这份复合构建。

## 运行时准备

首次使用需下载 Antigravity 原生运行时（约 33 MB，解压后约 242 MB），在应用引导页或设置中触发。

- **Root 模式**：下载到 `/data/local/tmp/agy`
- **免 Root 模式**：下载到应用私有目录，执行需要 Shizuku 已启动并已授权

### 多 AI 后端（可选）

- 预设后端（Codex / Claude Code / Gemini CLI / OpenCode / Qwen Code / Pi）需先在「设置 → Linux 独立环境」装好 Ubuntu 容器，再到「设置 → AI 后端」逐个安装并登录；适配器是 npm 全局包，不随 APK 打包。
- 自定义 OpenAI 兼容后端不需要安装任何东西，填 Base URL / API Key / 模型名即可用。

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
