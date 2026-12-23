# agyapp

在 Android 上运行 Google Antigravity（agy）CLI 的原生客户端：原生 Compose（COUI 设计规范）界面、多 AI 后端、生成式 UI 卡片、会话管理、插件市场、双运行时（Root / 免 Root）。

> 说明：本项目是客户端外壳，**不包含** Antigravity CLI 本体与任何 Google 上游二进制，运行时按需从官方地址下载。

## 功能

### 对话与会话

- **多会话管理**：ACP 常驻进程承载多个会话，支持新建、切换、改名、置顶、归档（含归档列表展开）、删除与分支；切回前台自动预热 ACP，离开时自动保存草稿
- **消息操作**：重新生成、编辑后重发、删除、复制、从任意消息分支；流式输出与思考块（可展开／收起）、自动生成会话标题、上下文用量提示、「回到最新」按钮与贴底滚动
- **会话搜索与导出**：当前会话全文搜索（正文与思考内容）并跳转命中；会话可导出为 JSON／Markdown／纯文本，并支持从 JSON 合并导入
- **任务状态**：任务运行中可继续输入排队，可中止执行；本轮产物与改动文件摘要、Diff 查看与「撤销这次」改动

### AI 后端

- **内置 Antigravity CLI**：开箱即用，支持全家族模型与推理档位（Low／Medium／High／Extra）、双模型编排（Planner + Executor）、项目 ID 与远程代理会话
- **预设多后端**：内置 Codex、Claude Code、Gemini CLI、OpenCode、Qwen Code、Pi 6 个预设，运行在 Ubuntu 24.04 独立 Linux 环境中，可在「设置 → AI 后端」一键安装适配器（npm 进度显示）、填 API Key 或走浏览器 OAuth 登录
- **自定义 OpenAI 兼容**：填 Base URL、API Key 与模型名即可直连 `/chat/completions`（流式），无需安装 CLI 或 Linux 环境，拥有独立二级设置页
- **按后端隔离**：每个后端拥有独立的 HOME、模型、额度与上下文保留策略；切换后端自动恢复各自会话上下文；非 agy 后端同样可调用 `phone-ctl` 与后台虚拟屏
- **CLI 运行时管理**：在「AI 后端」页检查官方新版本、覆盖安装并保留登录态（二次确认），并可查看中文 CLI 更新日志

### 生成式 UI 与富媒体

- **生成式 UI 卡片**：` ```ui ` 围栏 JSON 协议，原生渲染 30 种卡片（statistic／chart／table／comparison／timeline／form／workflow／bento／dashboard 等），支持表单提交回传、全屏放大页（字号缩放与复制）、收藏（收藏页搜索、类型筛选、批量删除）与分享为图片
- **围栏扩展**：`callout`／`compare`／`sources` 原生围栏；` ```webview ` 围栏内嵌 HTML 卡片，内置离线 ECharts／Chart.js，自动测高、深浅主题适配、嵌套滚动与放大页
- **Markdown 与公式**：代码高亮、表格横向滚动、引用；原生 Compose 渲染 LaTeX 公式（分数、根号、上下标、符号表、`\boxed` 等）
- **工具调用轨迹**：中文化时间线、连续同类步骤折叠、执行中自动收起到「已执行 N 步」头卡，可展开查看

### 控机与自动化

- **后台虚拟屏**：Agent 可在后台虚拟屏操作手机，不占用物理主屏；配套实时预览悬浮窗（可展开／贴边收起，任务结束自动释放）、虚拟屏手势与点击
- **phone-ctl 控机脚本**：内置 `phone-ctl` 命令行（open／screen／click／tap／swipe／send／key／flow／find-click／goto／look／ask／vdisplay 等），一键安装到终端；提供 PhoneBridge 本地服务与 Android 无障碍服务
- **定时任务**：支持一次性／每天／工作日／每周／间隔调度，精确闹钟触发后由后台会话执行，可配置通知方式（总是通知／有变化才通知／静默）；任务页可新建、启停、删除与查看下次运行时间
- **录制脚本（Flows）**：手动完成一遍流程即可生成可复用的控机脚本，支持管理、删除与在 Agent 中按名调用
- **子代理**：自定义子代理（`agents/<name>.md`），支持从 Claude Code 导入、切换当前子代理，新会话生效
- **审批与权限模式**：审批弹窗、DSH 风格四档权限预设（只读规划／…／完全权限，完全权限二次确认），会话级权限可在输入栏旁单独切换；可拦截危险工具调用并记录拦截次数

### 扩展与定制

- **插件市场**：读取官方 marketplace 清单，一键安装／卸载／授权／启停，自动标注可用／待授权／无法授权状态，支持从文件安装与修复插件网络
- **MCP 服务管理**：新增／删除 SSE／HTTP 或本地 stdio MCP 服务，查看服务状态，按需挂载
- **Skills**：内置技能列表，可启用／停用，状态变更自动重连生效
- **角色与提示词预设**：内置与自定义角色，新增自定义角色并管理描述与系统提示词
- **长期记忆库**：核心记忆每轮自动注入，可开关注入、配置容量与字数预算、按分类标签编辑与快速追加，支持全屏编辑 MEMORY.md 原文
- **工作区管理**：内置与自定义工作区切换（切换后重启连接），支持工作区路径与模板；可查看／编辑系统提示与工作区 AGENTS.md
- **工具与开关**：工具调用统计与最近调用，工具可启用／禁用并设置免审批；开关直接映射运行时 enable／disable

### 账号与额度

- **多账号**：保存、切换、删除多个账号，同步当前账号；登录流程支持 OAuth 授权链接与授权码粘贴
- **凭据健康**：检查凭据状态（已登录／过期／损坏／未登录）并提示修复
- **额度显示**：读取并展示各后端额度（5 小时刷新额度、每周额度等），额度不足时提醒

### 外观与体验

- **原生 UI**：Compose + [COUI](https://github.com/itoseo/COUI-Kit) 17.0.3 设计规范，全局视差转场；抽屉、顶栏与底栏毛玻璃／渐进模糊效果
- **主题与排版**：深浅色／跟随系统主题、界面缩放、正文字号与代码字号滑块
- **启动页**：系统 SplashScreen + 自适应矢量图标，等待会话加载完成后进入主界面
- **触感与动效**：触感反馈（Haptics）与页面转场动效
- **多形态适配**：宽屏自动分屏（折叠屏展开时分屏到右侧）；支持「在顶部超级岛显示任务与审批状态」（小米超级岛）
- **输入栏**：附件（图片／文件／拍照，数量上限提示）、点模型名切换思考档位、截屏即问
- **设置搜索**：按关键词搜索设置项（额度、代理、模型、权限等）直达

### 环境与维护

- **双运行时环境**：
  - **Root**：`/data/local/tmp/agy`，命令经 `su` 执行，全功能
  - **免 Root**：应用私有沙箱，不调用 `su`；执行 agent 二进制依赖 [Shizuku](https://shizuku.rikka.app/)
- **Linux 独立环境**：按需启动的 Ubuntu 24.04 容器（含 Node／Python／FFmpeg 等工具链），零驻留，可清理释放空间
- **内置终端**：Android Shell（root）与 Linux 容器切换，快捷命令、复制输出、清屏
- **备份与还原**：完整备份全部会话与设置（JSON）、一键还原（覆盖确认），以及会话单独导出／合并导入
- **诊断与日志**：查看最近运行日志与崩溃记录、复制日志、导出脱敏诊断包；CLI 更新日志
- **进程体检**：检测并清理失效／残留 PTY 与孤儿 CLI 进程；「结束全部 agy 进程」等价重启 ACP；清理服务端保存的会话记录
- **性能与稳定性**：ART 预编译优化（冷启动与滑动流畅度）、日志脱敏、原子写入、防管道死锁
- **网络与权限**：网络代理设置（http://127.0.0.1:7890 等）；权限健康与安全策略检查（Root、Shizuku、无障碍、悬浮窗、电池优化白名单）

### 更新

- **应用内更新**：设置 → 关于应用 检查 GitHub Release 新版本、应用内下载 APK 并拉起系统安装器、查看更新说明（支持中英原文与联网译文）
- **运行时更新**：AI 后端页检查 CLI 运行时新版本并覆盖安装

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
