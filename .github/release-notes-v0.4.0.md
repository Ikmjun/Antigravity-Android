## agyapp v0.4.0

Android 端 Google Antigravity CLI 原生客户端。

### 下载哪个？

| 文件 | 大小 | 说明 |
|---|---|---|
| **`app-fast.apk`** ⭐ **推荐** | ~12 MB | 正式使用选这个，体积小、更流畅 |
| `app-debug.apk` | ~24 MB | 调试包，仅供排查问题 |
| `SHA256SUMS.txt` | — | 校验和 |

> ⚠️ 两个包均使用 **Android Debug 证书**签名，仅供测试，请勿用于正式分发。

### 使用前提

- 首次启动需下载 Antigravity 运行时（约 33 MB，解压后 ~242 MB）
- **免 Root 模式必须先装 [Shizuku](https://shizuku.rikka.app/) 并保持运行**，否则 agent 无法启动
- Root 模式无此要求


### 本版变化

### 新增
- **settings**：合并应用与运行时检查更新，加更新日志入口与新版提示
- **update**：应用更新归关于页并支持应用内下载安装，运行时更新移入 AI 后端页
- **backends**：新增自定义 OpenAI 兼容后端（直连 /chat/completions 流式）
- **topbar**：更多菜单去掉「搜索当前对话」
- **browser**：完善内置浏览器（地址栏智能搜索、后退前进主页、进度条、错误页、菜单、下载、桌面版）
- **backends**：自定义 OpenAI 兼容表单默认折叠，点击展开
- **chat**：点击拍照/相册前先申请系统运行时权限
- **ui**：卡片收藏/取消收藏加确认弹窗；全应用删除类弹窗与按钮统一 COUI 破坏性红色
- **splash**：冷启动加入约 0.5 秒的启动页动画（品牌图标 + AGY 字样，淡出进入主界面）
- **splash**：启动页改用应用图标、缩短至约 0.3 秒，并按主题设置状态栏图标反色
- **splash**：接入 core-splashscreen，系统启动页与自绘启动页统一底色和图标
- **splash**：去掉自绘启动页只留系统 Splash；启动页图标改为矢量超清（potrace 描摹）

### 修复
- WebView 卡片纵向手势交还列表（pointerInteropFilter），展开后可上下滚动
- **linux-env**：修 du|awk 转义与超时、不混 stderr、SettingItem value 限宽
- **settings**：设置返回栈回到上一页；应用更新改弹窗并走代理；引导页补充 OpenAI 兼容说明
- **settings**：返回二级页时恢复上一页滚动位置
- **runtime**：「agy 运行时」行不再点击跳更新日志（去掉 onClick 与箭头）
- **terminal**：底栏按 COUI 规范修正（去冗余 insets、imePadding 移出 Scaffold、渲染器兜底、补 <34 普通底栏）
- **terminal**：终端页重做信息区与快捷命令、修清屏、底栏只留 NavigationBar
- **chat**：冷启动/切会话等列表完成首帧布局再滚到底，首帧用占位遮住顶部

### 性能
- 安全等价优化（预编译热路径正则、顶层常量提取、Lazy key/contentType 已齐备）

### 重构
- **backends**：自定义 OpenAI 兼容改为独立二级页面（AI 后端页只留入口）

### 其他
- 通用多后端（参考 dsh-go）：新增 Backends.kt 后端描述（agy 内置 + Codex/Claude Code/Gemini CLI/OpenCode/Qwen/Pi 六个 ACP 预设 + 自定义 ACP 命令，独立 HOME，能力位控制模型表/MCP/系统提示）；AcpConnector 按活动后端拼启动命令（agy 原样、其它走通用 HOME+PATH+exec 命令 参数）、仅 agy 带 _meta.antigravity 系统提示与 MCP/模型表；会话记录所属 backend，切后端清 acp 会话与旧 sessionId；新增设置→AI 后端页（切换/安装探测/增删自定义后端）；rpc 等待期间后端进程退出即提前返回，避免切换后 @Synchronized 卡 30 秒
- AI 后端支持在 Eta 的 Linux（Debian chroot）环境运行：新增 viaLinux 标记（Codex/Claude/Gemini/OpenCode/Qwen/Pi 预设默认走 Linux），Backends.ensureLinuxRunner 生成 linux-acp-run 脚本（nsenter 进 init 挂载命名空间 + 挂 dev/proc/sys/workspace/sdcard/system/apex + chroot，各自独立 HOME=/root/.agyapp-backends/<id>，补挂坏掉的 proc 挂载）；launchCommand/probe 走 runner；AcpConnector 对 viaLinux 后端用 runner 启动；后端页显示 Linux/宿主来源、自定义后端加「在 Linux 环境中运行」开关；已在 chroot 全局安装 @agentclientprotocol/codex-acp 与 @zed-industries/claude-code-acp，codex 二进制软链到 /usr/local/bin/codex
- 多后端改走 agy 自己的独立 Linux 环境 + 登录入口 + AGY 标题 + 引导页说明：linux-acp-run v5 改 chroot 到 /data/local/tmp/agy/linux/rootfs（Ubuntu 24.04，不再依赖 Eta 环境）；agy 独立 Linux 内已装 Node 20.18.1、codex-acp/claude-code-acp 及 codex 软链；后端页加登录按钮与登录弹窗（codex login 输出链接、一键打开浏览器、关闭即结束登录进程）与已登录状态；App 名改 AGY；引导页新增「可选·多 AI 后端支持」分区说明不内置 Linux/适配器（占空间）及要装的依赖并给一键 npm 安装入口
- 支持通过标准输入使用API密钥登录Codex并保留浏览器登录
- 为ClaudeCode添加独立的Anthropic密钥登录
- 为预设后端补充安装按钮并按需为Qwen和Pi配置独立Node环境
- 修复Codex密钥输入为空时无法跳转到获取密钥页面的问题
- 模型列表与选择按后端隔离：loadModels（antigravity models 兜底）仅 agy 生效，修掉切到 Codex 后模型面板仍显示 Gemini 列表；各后端模型分键保存（agy 用 model，其它 model_<id>），切后端时恢复各自模型；session/new 返回 availableModels/currentModelId 时非 agy 后端自动回落到后端默认模型并记住；模型面板支持 Codex 的 gpt-6.3-astra[low] 方括号档位解析，非 agy 隐藏「自动(Antigravity 推荐)」与 Orchestrator 编排；顶栏模型名用后端显示名；切后端与冷启动时非 agy 后端自动预热 session 以取模型表
- 修复两处「重新登录后掉线」与 Codex 会话报错：1) agy 重新登录后 CLI 不认登录：新版 CLI 的 unified 凭证必须配套 antigravity-oauth-token-unified-session 标记文件，缺它时（App 登录前会 run antigravity logout 把标记删掉）即便 token 未过期、有 refresh_token，CLI 也直接报 Please sign in 且不自动续期；AccountVault 新增 ensureUnifiedSession()，在登录后 syncActive、fixTokenPerms/fixPermsUnder、switchTo、restoreActiveTokenFromVault 时补建标记并 chmod 600，AccountSync 跨环境同步也带上 unified 凭证与标记；2) Codex 发消息报「会话建立失败：服务端返回错误：Internal error」：codex-acp 的 thread 在第一条用户消息前不落盘（预热 session/new 建的空会话），ACP 进程重启后 session/load 返回 error（不是超时），旧逻辑只在 resp==null 时才降级 session/new；改为 session/load 只要没拿到 result 就清掉死指针重建会话；认证类错误重试匹配扩到 please sign in / not signed in / not logged in
- 六个内置后端全部补齐 + 通用登录 + 新版 ACP 模型表：1) Gemini CLI/OpenCode/Qwen Code/Pi 已装进 agy 独立 Linux 并可 initialize，qwen 预设参数改 --acp；2) 新增 BackendLoginDialog：Gemini/Qwen/Pi/OpenCode 填 API Key 写后端 HOME 的 .agyapp-env（启动前 set -a source 导出），Claude 支持 API Key 与「浏览器登录」（PTY 跑 claude-agent-sdk cli.js setup-token，粘贴授权码捕获 sk-ant-oat 长效 token 写 .agyapp-oauth-token 并优先使用），Codex 保留 API Key+浏览器登录；登录/换 Key 后自动重启当前后端 ACP；3) AcpConnector 解析新版 ACP 的 configOptions(category=model) 模型表（opencode/pi），切模型对这类会话发 session/set_config_option 而非 session/set_model；非 agy 后端的 Authentication required 不再徒劳重建 ACP；Linux 后端 cwd/additionalDirectories 经 Backends.linuxPathFor 翻译为 /sdcard 或 /workspace（修 opencode realPath(cwd) ENOENT 导致「OpenCode service failure」）；切后端进既有会话时非 agy 模型优先用 model_<id> 全局值而非旧后端 session.model；4) 非 agy 后端的错误卡快捷条「去登录」直接弹当前后端登录弹窗；模型面板支持 opencode/ 斜杠前缀 id；引导页/AI 后端页文案补全六个预设。实测 OpenCode 免登录自带免费模型收发正常（big-pickle → 切 flint-v1.1-free 后发消息回 OK）
- 降低构建内存/CPU占用：gradle.properties 把 Gradle daemon 与 Kotlin 编译 daemon 的堆从 1024m 压到 896m 并改 SerialGC、限制 workers.max=2、关 vfs 文件监听；scripts/build_mem.sh 构建默认 nice -n 15 + ionice -c 3 低优先级跑（UI 线程优先，不再一编译就卡）。实测增量 135 秒出包，结束后可用内存 8.4 GB
- 额度按当前 AI 后端同步显示：1) runtime 新增 refreshBackendQuota——codex 后端起临时 codex app-server 走 JSON-RPC account/rateLimits/read 拉真实额度（primary=5小时、secondary=每周，usedPercent/resetsAt/windowDurationMins + planType），解析成 QuotaDetail codex 字段；其它非 agy 后端不再执行 antigravity usage，清空额度并标记该后端不支持；2) QuotaDetail 增加 codex5h/codexWeekly/codexPlan/backend 字段，QuotaStore 增加按后端缓存 quota_backend_cache（切后端先展示缓存再后台刷新），switchBackend 清旧后端额度并读新后端缓存后触发刷新；低额度通知与 quotaOneLine 覆盖 Codex 项；3) 额度面板 QuotaBottomSheet 按 backendId 渲染：agy 原样（两模型组+7 天趋势）、codex 显示「Codex（ChatGPT Plus 套餐）」5 小时/每周余量与说明、其余后端显示「XX 不提供额度查询」。实测：Codex 后端自动拉到 5h 81% · 周 81%（2小时52分后重置 / 12-27 11:24 重置），agy 仍为 G 87% · C 100%，opencode 显示不提供额度查询
- Claude Code 后端额度同步：Backends.claudeUsage 在 agy Linux 环境里 curl GET https://api.anthropic.com/api/oauth/usage（与 claude CLI 的 /usage 同源，Bearer + anthropic-beta: oauth-2025-04-20，User-Agent claude-code/2.1.44），token 优先取 $HOME/.claude/.credentials.json 的 claudeAiOauth.accessToken（未过期时），其次 .agyapp-oauth-token（setup-token）；claudeCcDetailFrom 解析 five_hour/seven_day/seven_day_sonnet 的 utilization（0~1 折算剩余百分比）与 resets_at（normalizeToUtcZ 归一成 UTC）；QuotaDetail 新增 cc5h/ccWeekly/ccSonnetWeekly 字段与 backendQuotaNote（拿不到时的原因，如未用订阅登录/接口报错）；refreshBackendQuota 的 claude 分支接入，低额度通知与 quotaOneLine 覆盖 Claude 项；QuotaStore 后端缓存同步新字段；额度面板 claude 分支显示「Claude（订阅）」5 小时/每周（Sonnet 每周若有）+ 说明，拿不到时显示原因；无 OAuth token 时提示「未登录 Claude 订阅（没有 OAuth token），只有 API Key 时无法查询订阅额度」——已实测接口可达（假 token 返回 OAuth access token is invalid 被正确解析），面板渲染正常
- 界面改版 + 非 agy 后端也能调用 phone-ctl / 虚拟屏：1) 「AI 后端」页重排：每行 2 字母品牌色徽标 + 名称（当前后端 accent + 「使用中」徽章）+ 状态圆点（已登录/未登录/未安装/免登录可用/检测中，登录态检测完前不闪「未登录」），右侧只留短动作（登录改成 accent 文字链接 + 使用/安装次按钮），自定义后端表单和三组预设改成 COUI TextField 卡片，预设 label 去掉括号里的命令名，说明文案精简；2) 登录弹窗重写为 COUI TextField（带标题、获取链接做成 trailing 文字），额度面板 codex/claude/其它 三态收紧为 QuotaGroup+footer / QuotaEmpty 空态，删掉冗余的「说明/当前后端」分组；3) Backends runner v6：chroot 内挂 /system /apex(含 com.android.runtime) /linkerconfig /vendor /system_ext /product，/dev 改为 --rbind 补 /dev/binderfs（否则 chroot 里 am/input/dumpsys 连不上 binder），把 App filesDir 挂到 chroot /usr/local/lib/agyapp/host 并生成 /usr/local/bin/phone-ctl 包装脚本（AGY_BRIDGE_ENV 指向共享 bridge.env），PATH 追加 /system/bin；启动 viaLinux 后端前先 PhoneCtlInstaller.ensureInstalled，这样 Codex/Claude 等在 chroot 里也能 phone-ctl 控屏/开虚拟屏；4) SYSTEM_APPEND 与 AGENTS.md 补「后台虚拟屏 phone-ctl vdisplay on/status/off」用法（含旧 AGENTS.md 模板原地升级），提示 Codex 等非 agy 后端会调用虚拟屏
- 后端适配器改为自动安装 + 显示 npm 进度；修 codex 续聊报「缺少 sessionId」：1) Backends.linuxNpmInstall 新增 onProgress 回调（逐行读 npm 输出，300ms 节流回报最新一行）；2) 引导页：Linux 环境就绪但 codex-acp/claude-code-acp 未安装时自动开始安装（不必手点），安装过程实时显示 npm 最新输出，标题从「可选」改为「多 AI 后端支持」；3) 设置 → AI 后端：点未安装的后端行直接开始安装并在装完后自动切换到该后端（按钮只安装），行内状态「正在安装… <npm 输出>」；4) AcpConnector：codex-acp 的 session/load 成功结果只有 models/configOptions/modes、不带 sessionId，导致续聊既有 Codex 会话时报「服务端返回的会话缺少 sessionId」——load 时用请求里传入的 session.agyId 补齐（实测点重试后旧会话成功恢复并继续流式回复）
- 点虚拟屏 × 关闭时同时停止正在跑的会话：VirtualDisplayOverlayHost.finalizeClose 在隐藏虚拟屏、释放虚拟屏之前，对 runningSessions 逐个清 waiting 队列并调用 cancel(sid)（发 session/cancel、把该轮标成已暂停、停 RunService），并把 userControlling/paused 复位（原来只隐藏浮窗+停虚拟屏+关开关，agent 还在后台继续跑、继续对刚关掉的虚拟屏做操作）
- 新增「自改版」selfdev（包名 com.agyapp.client.selfdev，可与主版共存，供 Codex 改自己时构建/安装不杀主版）：1) build.gradle.kts 新增 selfdev buildType（applicationIdSuffix=.selfdev、桌面名「AGY 自改」经 manifestPlaceholders appLabel，开启 buildConfig）；scripts/build_mem.sh 支持 selfdev / selfdev-keep / fast / fast-keep，产物 app/build/outputs/apk/selfdev/app-selfdev.apk；2) 新增 DevSeed：selfdev 首次启动用 su 把主版 files/（会话、账号、记忆、persona）与 shared_prefs/*.xml 拷过去（不拷 bin/backends/bridge.env/cli.pid），只在真拷成功后才落 marker，并在每次 refreshRuntime 重试（自改版新 uid 尚未授 Root 时首次启动会失败，授完 Root 回来能补上并提示重开）；3) PhoneCtlInstaller 生成的 phone-ctl 里 SELF_PKG/SELF_ACT 改为按运行时真实包名（selfdev 下不再写死主版包名）；AGENTS.md 补「自改版」用法。已产物验证 package=com.agyapp.client.selfdev / label=AGY 自改，装机运行正常并已从主版同步会话
- 构建硬限流（防把手机吃满）：build_mem.sh 加 taskset 绑后 4 核（nproc<6 时后 2 核）+ nice 19 + ionice idle + --max-workers=1；gradle.properties 的 Gradle/Kotlin daemon 都加 -XX:ActiveProcessorCount=2、org.gradle.workers.max=1、org.gradle.priority=low；AGENTS.md 构建入口改用 /data/local/tmp/agyapp-build.sh 并记挂载叠层坑。根因清理：Eta rootfs 的挂载被反复叠挂到 7.3 万条 mountinfo（mount 报 No space left on device、整机卡），用 MNT_DETACH 清到 191→现 479，agyapp-build.sh 探针失效时先 dedup（umount -l 旧层）再重挂。实测 nice=19、cpus=4-7 生效，构建 225s 成功
- 切回 Codex 后模型选错 + 额度刷不出来的修复：1) ensureSession 的模型归属判断改用「进入前的 session.backend」（原代码解析出 sid 后立刻把 session.backend 改成当前后端，导致切回 Codex 时拿旧后端的 session.model 去比 Codex 模型表，不在表里又回落到后端默认，表现为模型选择错误）；2) 切后端时在途请求竞态：ensureSession 在请求返回后核对 Backends.activeId 已变就丢弃结果、models 更新回调里核对 backendId、applyModelList 只对 agy、ago 额度只写缓存不改 UI，避免旧后端的模型表/额度串进新后端；3) 额度刷新改走已连着的 codex-acp 的 ACP 方法 quota/status（复用同一 codex app-server 的账号限额，秒回不另起进程），并监听 quota/status_update 通知实时更新，acpQuotaStatus 解析 pools→QuotaDetail（usedPercent 折算剩余）；switching 后不再并排 ioPool 刷新，改为 warmupAcp(refreshQuota=true) 等 ACP 连上再刷；回退的独立 codex app-server 查询超时 25s→45s；4) 非 agy 后端的 initialize/session new|load 超时 30/20s→45s（codex app-server 冷启动要拉模型表/同步插件/连 MCP，网络差时 20s 必超时，表现为要等很久才恢复）；5) /data/local/tmp/agyapp-build.sh 改为 mount --make-rprivate + busybox umount -l 一次清掉该路径所有叠挂层（之前 dedup 没清干净、还沿 peer group 传播，导致挂载又涨到千条/看不到 /workspace），现在每次只留 1 层
- 切后端（Codex ↔ Antigravity）不丢上下文：Session 新增 backendSessions / backendModels（backendId → 各自的 ACP sessionId / modelId，落盘到会话 JSON）；ensureSession 按当前后端取各自存的 sessionId 决定 session/load 或 session/new（旧数据没 map 时仅在会话本来就属于当前后端才沿用 agyId），load 失效只清当前后端那一条死指针，成功后写回 backendSessions 并 save()；模型选择也按后端记进会话（ensureSession 与 pickModel 都写 backendModels，select 时优先取当前后端的记录）。根因：以前只有一个 agyId/session.model 字段，切到 Codex 会覆盖 agy 的会话 id 与模型，切回 agy 只能新建会话、上下文全丢
- 统一各后端「切回来能续上上下文」（4 条一起做）：1) Session 新增 cwdHost：会话第一次建 ACP 会话时的工作区路径钉住并落盘，之后 session/load 永远用同一 cwd（修 Claude/Gemini/Qwen/Pi 按 cwd 分目录存会话、换工作区就找不到）；2) 空会话不持久化 backendSessions：只有真的发过用户消息（runPrompt 里 ensureSession 成功后、或在 ensureSession 里检测到已有 User turn）才把 sid 记进 backendSessions 并占租约，避免 Codex 没 rollout 文件的空壳 thread 重启后 load 必失败（no rollout found）；3) 新增 SessionLease：/data/local/tmp/agy/backend-session-locks/<backend>__<sid>.lock 写「包名 pid」租约（经 su 读写），load 前 heldByOther 检查——被另一个活实例（主版/自改版）占着就直接新建不去抢，切后端/停 ACP/kill 时 releaseAllOwned，启动时 purgeStale 清死进程残留；4) load 失败按错误分类（loadFailurePlan）：thread_active_writer / already has an active writer / in use by another Codex client → 先 killOwnAcpProcesses 清本机残留 ACP 进程再 load 重试一次，仍失败才新建；no rollout / Session not found / 超时 → 直接新建。实测装机后 lock 文件已生成（codex__01a29cc7….lock 内容 “com.agyapp.client 25718”）
- 内嵌 WebView 可视化提示链路修复（每轮注入+硬约束+AGENTS.md v2）+ 内嵌 WebView 渲染
- 消息内联卡片统一到 COUI 规范（WebView/代码块/表格/引用/公式/图片）
- 内联卡片动作改轻量文字链，去掉胶囊按钮
- 表格按内容宽度排版并支持横向滚动，WebView 允许横滚，卡片标题左对齐
- 表格加列间竖线
- 修复对话自动滚动：区分程序滚动、滚到真底部、用户上滑不再被拉回
- 性能优化：流式重组与正则节流、Markdown 自适应采样、WebView/工具卡细节
- 原生卡片：callout/compare/sources 围栏解析与 COUI 渲染
- 生成式 UI 第一批：```ui 卡片 JSON 协议与渲染器 + 10 种核心卡片
- 生成式 UI 第二批：chart/table/prediction/research/evidence/proscons/decision/workflow/dashboard 原生渲染
- 生成式 UI 第三批：profile/feature/recommendation/code/file/media/calendar/map/form/bento
- 生成式 UI 第四批：布局引擎、```ui 提示词与协议文档
- 裸 HTML 自动包成 webview 卡片 + 提示词禁止裸写 HTML
- 修复行内 ``` 围栏错位 + webview HTML 的 <\/ 反转义
- 卡片观感：WebView 深色适配+标题、ui 表格按内容列宽、卡片头单行、提示词优先 ui 卡
- 卡片收藏：持久化收藏 + 收藏页 + 抽屉入口
- WebView 卡片：深色模式色彩矫正 + 按实测内容高度展开
- 提示词策略单一来源 PromptPolicy：时间线/流程优先 HTML 彩色时间线，三处提示词统一插值（AGENTS.md v7）
- WebView 卡片滑动修复：纵向拖动直接驱动聊天列表 dispatchRawDelta
- WebView 卡片嵌套滚动：内部先上下滑，到边再滚聊天列表
- WebView 卡片「放大」改为全屏二级页面（WebViewZoomScreen），去掉内联展开
- 卡片分享改为图片分享 + 复制文本可读化 + 来源链接限 scheme + 启动即升级 AGENTS.md
- 卡片交互补齐：表单提交回传、收藏来源+搜索筛选批量删、原生块收藏入口
- WebView 卡片：裁切提示+嵌套惯性；放大页字号缩放与复制原文
- 提示词按场景注入 + ECharts/Chart.js 本地 assets 离线加载
- render_cards MCP 工具化 + AiCards 拆分为 5 文件 + 解析层单元测试
- 卡片分享截图铺不透明底色（修复深色主题白字消失）
- 收藏/放大页顶栏模糊（内容滚入顶栏下）、CDN 重写顺序修复、LocalMcpServer 协议测试、md 块分享与表单持久化
- 放大页恢复顶栏下方布局（撤掉 WebView 叠层与 body padding 注入），修复滚动不顺
- COUI 观感统一：卡头统一(标题/收藏+⋯菜单)、主色收敛、ui表竖线、---分隔线、顶栏渐隐调柔
- 修复 ui 卡片底铺：按圆角轮廓 drawOutline（修直角/外凸）
- 修复卡片绘制 StackOverflowError 闪退：轮廓改在 record 外用显式 Density 预计算
- 构建提速：新增 dev 不压缩包、开启 configuration-cache、workers.max=2
- build_mem.sh 命令行 --max-workers 1→2（让 gradle.properties 的 workers.max=2 真正生效）
- WebView 卡片：内容高自动适配、测高校准、底部圆角裁切
- WebView 卡片根因修复：测高 CSS px==dp 不再除 density、内容加 16dp COUI 内距（不贴边）
- 放大页：去掉 COUI Scaffold 逐帧 backdrop 录制（修滑动不跟手）+ HTML backdrop-filter 顶栏真模糊
- 放大页补不透明页面底色（修透明透出聊天、像真二级页）
- 放大页：修 CSS 单位错(模糊条/留白 3 倍大)、顶栏改回 COUI TopAppBar、模糊降负载
- 放大页：滚动时关 backdrop-filter 修滑动卡住，停手后恢复顶栏模糊
- 放大页改用 COUI 原生滚动与原生顶栏模糊（LazyColumn + 不可滚 WebView + Scaffold backdrop）
- 放大页：WebView 加 pointerInteropFilter 把纵向手势交还给 LazyColumn（修滑不动）
- 修一卡一卡根因：pointerInteropFilter 局部坐标随节点滚动污染位移，按 dispatchRawDelta 实际消费量补偿（放大页+聊天卡）
- 放大页观感：顶栏动作收进 ⋯ 菜单、浅色下 HTML 淡色文字加深(LIGHT_DIM_JS)
- 修一卡一卡真因：改用 rawY 屏幕坐标算手势位移（弃 scrollCarry，同帧多 MOVE 会算错）；放大页补 fling
- WebView 注入 CSS：去掉点击/聚焦/选中产生的蓝色框（tap-highlight/focus outline/selection）
- COUI 卡片观感：提示词加 COUI HTML 规范 + 客户端注入 COUI 化覆盖 CSS
- 修滑不动根因：pointerInteropFilter 的 rawY 实为局部 y，改用 nodeTop+ev.y 还原手指屏幕坐标（放大页+聊天卡）
- 接入 COUI 未用组件第一批：icon.Icon 全局替换、ProgressBar、Chip/ChipTabRow、Footer、TextFieldSelector、CollapsingTopAppBar、Fab
- 接入 COUI 未用组件第二批：WheelPicker/CalendarPicker、FloatingToolbar、NavigationBar、LoadingDialog、TopAppBarSearch、couiGlassPanel、Metaball
- 修 PtyJanitor 脚本死循环：排除脚本自身 PID/PPID、grep 排除自身、tr 加 timeout（防读已消失 /proc cmdline 空转 90% CPU）
- 修数学公式 LaTeX：支持 \boxed 等命令（不再把 boxed 当正文输出）+ 块级 Boxed 节点 + 单测
- **browser**：remove: 删除内置浏览器功能（页面、入口、菜单项与相关文案）
- **terminal**：style: 终端页视觉重做（卡片分层、胶囊快捷命令、紧凑输入行）

---

### 完整变更（开发者）

<details><summary>新增（12）</summary>

- (settings) 合并应用与运行时检查更新，加更新日志入口与新版提示 — `fd98296`
- (update) 应用更新归关于页并支持应用内下载安装，运行时更新移入 AI 后端页 — `92380f1`
- (backends) 新增自定义 OpenAI 兼容后端（直连 /chat/completions 流式） — `ca53df2`
- (topbar) 更多菜单去掉「搜索当前对话」 — `6465b57`
- (browser) 完善内置浏览器（地址栏智能搜索、后退前进主页、进度条、错误页、菜单、下载、桌面版） — `9114618`
- (backends) 自定义 OpenAI 兼容表单默认折叠，点击展开 — `324f4cc`
- (chat) 点击拍照/相册前先申请系统运行时权限 — `4b834b8`
- (ui) 卡片收藏/取消收藏加确认弹窗；全应用删除类弹窗与按钮统一 COUI 破坏性红色 — `a8ac644`
- (splash) 冷启动加入约 0.5 秒的启动页动画（品牌图标 + AGY 字样，淡出进入主界面） — `69a917b`
- (splash) 启动页改用应用图标、缩短至约 0.3 秒，并按主题设置状态栏图标反色 — `6e83f27`
- (splash) 接入 core-splashscreen，系统启动页与自绘启动页统一底色和图标 — `20179a9`
- (splash) 去掉自绘启动页只留系统 Splash；启动页图标改为矢量超清（potrace 描摹） — `a5c771f`

</details>

<details><summary>修复（8）</summary>

- WebView 卡片纵向手势交还列表（pointerInteropFilter），展开后可上下滚动 — `c325916`
- (linux-env) 修 du|awk 转义与超时、不混 stderr、SettingItem value 限宽 — `c901ce0`
- (settings) 设置返回栈回到上一页；应用更新改弹窗并走代理；引导页补充 OpenAI 兼容说明 — `064290e`
- (settings) 返回二级页时恢复上一页滚动位置 — `3207748`
- (runtime) 「agy 运行时」行不再点击跳更新日志（去掉 onClick 与箭头） — `729f0c5`
- (terminal) 底栏按 COUI 规范修正（去冗余 insets、imePadding 移出 Scaffold、渲染器兜底、补 <34 普通底栏） — `0ee4559`
- (terminal) 终端页重做信息区与快捷命令、修清屏、底栏只留 NavigationBar — `d88f60f`
- (chat) 冷启动/切会话等列表完成首帧布局再滚到底，首帧用占位遮住顶部 — `47cd790`

</details>

<details><summary>性能（1）</summary>

- 安全等价优化（预编译热路径正则、顶层常量提取、Lazy key/contentType 已齐备） — `5d4d32e`

</details>

<details><summary>重构（1）</summary>

- (backends) 自定义 OpenAI 兼容改为独立二级页面（AI 后端页只留入口） — `5f8cff0`

</details>

<details><summary>测试（1）</summary>

- add Robolectric Compose UI smoke tests + sync ai-cards docs — `eecdaa7`

</details>

<details><summary>其他（75）</summary>

- 通用多后端（参考 dsh-go）：新增 Backends.kt 后端描述（agy 内置 + Codex/Claude Code/Gemini CLI/OpenCode/Qwen/Pi 六个 ACP 预设 + 自定义 ACP 命令，独立 HOME，能力位控制模型表/MCP/系统提示）；AcpConnector 按活动后端拼启动命令（agy 原样、其它走通用 HOME+PATH+exec 命令 参数）、仅 agy 带 _meta.antigravity 系统提示与 MCP/模型表；会话记录所属 backend，切后端清 acp 会话与旧 sessionId；新增设置→AI 后端页（切换/安装探测/增删自定义后端）；rpc 等待期间后端进程退出即提前返回，避免切换后 @Synchronized 卡 30 秒 — `c266032`
- AI 后端支持在 Eta 的 Linux（Debian chroot）环境运行：新增 viaLinux 标记（Codex/Claude/Gemini/OpenCode/Qwen/Pi 预设默认走 Linux），Backends.ensureLinuxRunner 生成 linux-acp-run 脚本（nsenter 进 init 挂载命名空间 + 挂 dev/proc/sys/workspace/sdcard/system/apex + chroot，各自独立 HOME=/root/.agyapp-backends/<id>，补挂坏掉的 proc 挂载）；launchCommand/probe 走 runner；AcpConnector 对 viaLinux 后端用 runner 启动；后端页显示 Linux/宿主来源、自定义后端加「在 Linux 环境中运行」开关；已在 chroot 全局安装 @agentclientprotocol/codex-acp 与 @zed-industries/claude-code-acp，codex 二进制软链到 /usr/local/bin/codex — `02fd6b0`
- 多后端改走 agy 自己的独立 Linux 环境 + 登录入口 + AGY 标题 + 引导页说明：linux-acp-run v5 改 chroot 到 /data/local/tmp/agy/linux/rootfs（Ubuntu 24.04，不再依赖 Eta 环境）；agy 独立 Linux 内已装 Node 20.18.1、codex-acp/claude-code-acp 及 codex 软链；后端页加登录按钮与登录弹窗（codex login 输出链接、一键打开浏览器、关闭即结束登录进程）与已登录状态；App 名改 AGY；引导页新增「可选·多 AI 后端支持」分区说明不内置 Linux/适配器（占空间）及要装的依赖并给一键 npm 安装入口 — `00e751c`
- 支持通过标准输入使用API密钥登录Codex并保留浏览器登录 — `4cf1e26`
- 为ClaudeCode添加独立的Anthropic密钥登录 — `691a450`
- 为预设后端补充安装按钮并按需为Qwen和Pi配置独立Node环境 — `1fe4757`
- 修复Codex密钥输入为空时无法跳转到获取密钥页面的问题 — `9cca1d6`
- 模型列表与选择按后端隔离：loadModels（antigravity models 兜底）仅 agy 生效，修掉切到 Codex 后模型面板仍显示 Gemini 列表；各后端模型分键保存（agy 用 model，其它 model_<id>），切后端时恢复各自模型；session/new 返回 availableModels/currentModelId 时非 agy 后端自动回落到后端默认模型并记住；模型面板支持 Codex 的 gpt-6.3-astra[low] 方括号档位解析，非 agy 隐藏「自动(Antigravity 推荐)」与 Orchestrator 编排；顶栏模型名用后端显示名；切后端与冷启动时非 agy 后端自动预热 session 以取模型表 — `e533930`
- 修复两处「重新登录后掉线」与 Codex 会话报错：1) agy 重新登录后 CLI 不认登录：新版 CLI 的 unified 凭证必须配套 antigravity-oauth-token-unified-session 标记文件，缺它时（App 登录前会 run antigravity logout 把标记删掉）即便 token 未过期、有 refresh_token，CLI 也直接报 Please sign in 且不自动续期；AccountVault 新增 ensureUnifiedSession()，在登录后 syncActive、fixTokenPerms/fixPermsUnder、switchTo、restoreActiveTokenFromVault 时补建标记并 chmod 600，AccountSync 跨环境同步也带上 unified 凭证与标记；2) Codex 发消息报「会话建立失败：服务端返回错误：Internal error」：codex-acp 的 thread 在第一条用户消息前不落盘（预热 session/new 建的空会话），ACP 进程重启后 session/load 返回 error（不是超时），旧逻辑只在 resp==null 时才降级 session/new；改为 session/load 只要没拿到 result 就清掉死指针重建会话；认证类错误重试匹配扩到 please sign in / not signed in / not logged in — `cb710a0`
- 六个内置后端全部补齐 + 通用登录 + 新版 ACP 模型表：1) Gemini CLI/OpenCode/Qwen Code/Pi 已装进 agy 独立 Linux 并可 initialize，qwen 预设参数改 --acp；2) 新增 BackendLoginDialog：Gemini/Qwen/Pi/OpenCode 填 API Key 写后端 HOME 的 .agyapp-env（启动前 set -a source 导出），Claude 支持 API Key 与「浏览器登录」（PTY 跑 claude-agent-sdk cli.js setup-token，粘贴授权码捕获 sk-ant-oat 长效 token 写 .agyapp-oauth-token 并优先使用），Codex 保留 API Key+浏览器登录；登录/换 Key 后自动重启当前后端 ACP；3) AcpConnector 解析新版 ACP 的 configOptions(category=model) 模型表（opencode/pi），切模型对这类会话发 session/set_config_option 而非 session/set_model；非 agy 后端的 Authentication required 不再徒劳重建 ACP；Linux 后端 cwd/additionalDirectories 经 Backends.linuxPathFor 翻译为 /sdcard 或 /workspace（修 opencode realPath(cwd) ENOENT 导致「OpenCode service failure」）；切后端进既有会话时非 agy 模型优先用 model_<id> 全局值而非旧后端 session.model；4) 非 agy 后端的错误卡快捷条「去登录」直接弹当前后端登录弹窗；模型面板支持 opencode/ 斜杠前缀 id；引导页/AI 后端页文案补全六个预设。实测 OpenCode 免登录自带免费模型收发正常（big-pickle → 切 flint-v1.1-free 后发消息回 OK） — `92a7f0c`
- 降低构建内存/CPU占用：gradle.properties 把 Gradle daemon 与 Kotlin 编译 daemon 的堆从 1024m 压到 896m 并改 SerialGC、限制 workers.max=2、关 vfs 文件监听；scripts/build_mem.sh 构建默认 nice -n 15 + ionice -c 3 低优先级跑（UI 线程优先，不再一编译就卡）。实测增量 135 秒出包，结束后可用内存 8.4 GB — `33f0445`
- 额度按当前 AI 后端同步显示：1) runtime 新增 refreshBackendQuota——codex 后端起临时 codex app-server 走 JSON-RPC account/rateLimits/read 拉真实额度（primary=5小时、secondary=每周，usedPercent/resetsAt/windowDurationMins + planType），解析成 QuotaDetail codex 字段；其它非 agy 后端不再执行 antigravity usage，清空额度并标记该后端不支持；2) QuotaDetail 增加 codex5h/codexWeekly/codexPlan/backend 字段，QuotaStore 增加按后端缓存 quota_backend_cache（切后端先展示缓存再后台刷新），switchBackend 清旧后端额度并读新后端缓存后触发刷新；低额度通知与 quotaOneLine 覆盖 Codex 项；3) 额度面板 QuotaBottomSheet 按 backendId 渲染：agy 原样（两模型组+7 天趋势）、codex 显示「Codex（ChatGPT Plus 套餐）」5 小时/每周余量与说明、其余后端显示「XX 不提供额度查询」。实测：Codex 后端自动拉到 5h 81% · 周 81%（2小时52分后重置 / 12-27 11:24 重置），agy 仍为 G 87% · C 100%，opencode 显示不提供额度查询 — `437979f`
- Claude Code 后端额度同步：Backends.claudeUsage 在 agy Linux 环境里 curl GET https://api.anthropic.com/api/oauth/usage（与 claude CLI 的 /usage 同源，Bearer + anthropic-beta: oauth-2025-04-20，User-Agent claude-code/2.1.44），token 优先取 $HOME/.claude/.credentials.json 的 claudeAiOauth.accessToken（未过期时），其次 .agyapp-oauth-token（setup-token）；claudeCcDetailFrom 解析 five_hour/seven_day/seven_day_sonnet 的 utilization（0~1 折算剩余百分比）与 resets_at（normalizeToUtcZ 归一成 UTC）；QuotaDetail 新增 cc5h/ccWeekly/ccSonnetWeekly 字段与 backendQuotaNote（拿不到时的原因，如未用订阅登录/接口报错）；refreshBackendQuota 的 claude 分支接入，低额度通知与 quotaOneLine 覆盖 Claude 项；QuotaStore 后端缓存同步新字段；额度面板 claude 分支显示「Claude（订阅）」5 小时/每周（Sonnet 每周若有）+ 说明，拿不到时显示原因；无 OAuth token 时提示「未登录 Claude 订阅（没有 OAuth token），只有 API Key 时无法查询订阅额度」——已实测接口可达（假 token 返回 OAuth access token is invalid 被正确解析），面板渲染正常 — `4b52a14`
- 界面改版 + 非 agy 后端也能调用 phone-ctl / 虚拟屏：1) 「AI 后端」页重排：每行 2 字母品牌色徽标 + 名称（当前后端 accent + 「使用中」徽章）+ 状态圆点（已登录/未登录/未安装/免登录可用/检测中，登录态检测完前不闪「未登录」），右侧只留短动作（登录改成 accent 文字链接 + 使用/安装次按钮），自定义后端表单和三组预设改成 COUI TextField 卡片，预设 label 去掉括号里的命令名，说明文案精简；2) 登录弹窗重写为 COUI TextField（带标题、获取链接做成 trailing 文字），额度面板 codex/claude/其它 三态收紧为 QuotaGroup+footer / QuotaEmpty 空态，删掉冗余的「说明/当前后端」分组；3) Backends runner v6：chroot 内挂 /system /apex(含 com.android.runtime) /linkerconfig /vendor /system_ext /product，/dev 改为 --rbind 补 /dev/binderfs（否则 chroot 里 am/input/dumpsys 连不上 binder），把 App filesDir 挂到 chroot /usr/local/lib/agyapp/host 并生成 /usr/local/bin/phone-ctl 包装脚本（AGY_BRIDGE_ENV 指向共享 bridge.env），PATH 追加 /system/bin；启动 viaLinux 后端前先 PhoneCtlInstaller.ensureInstalled，这样 Codex/Claude 等在 chroot 里也能 phone-ctl 控屏/开虚拟屏；4) SYSTEM_APPEND 与 AGENTS.md 补「后台虚拟屏 phone-ctl vdisplay on/status/off」用法（含旧 AGENTS.md 模板原地升级），提示 Codex 等非 agy 后端会调用虚拟屏 — `301b67c`
- 后端适配器改为自动安装 + 显示 npm 进度；修 codex 续聊报「缺少 sessionId」：1) Backends.linuxNpmInstall 新增 onProgress 回调（逐行读 npm 输出，300ms 节流回报最新一行）；2) 引导页：Linux 环境就绪但 codex-acp/claude-code-acp 未安装时自动开始安装（不必手点），安装过程实时显示 npm 最新输出，标题从「可选」改为「多 AI 后端支持」；3) 设置 → AI 后端：点未安装的后端行直接开始安装并在装完后自动切换到该后端（按钮只安装），行内状态「正在安装… <npm 输出>」；4) AcpConnector：codex-acp 的 session/load 成功结果只有 models/configOptions/modes、不带 sessionId，导致续聊既有 Codex 会话时报「服务端返回的会话缺少 sessionId」——load 时用请求里传入的 session.agyId 补齐（实测点重试后旧会话成功恢复并继续流式回复） — `ee45200`
- 点虚拟屏 × 关闭时同时停止正在跑的会话：VirtualDisplayOverlayHost.finalizeClose 在隐藏虚拟屏、释放虚拟屏之前，对 runningSessions 逐个清 waiting 队列并调用 cancel(sid)（发 session/cancel、把该轮标成已暂停、停 RunService），并把 userControlling/paused 复位（原来只隐藏浮窗+停虚拟屏+关开关，agent 还在后台继续跑、继续对刚关掉的虚拟屏做操作） — `c385a53`
- 新增「自改版」selfdev（包名 com.agyapp.client.selfdev，可与主版共存，供 Codex 改自己时构建/安装不杀主版）：1) build.gradle.kts 新增 selfdev buildType（applicationIdSuffix=.selfdev、桌面名「AGY 自改」经 manifestPlaceholders appLabel，开启 buildConfig）；scripts/build_mem.sh 支持 selfdev / selfdev-keep / fast / fast-keep，产物 app/build/outputs/apk/selfdev/app-selfdev.apk；2) 新增 DevSeed：selfdev 首次启动用 su 把主版 files/（会话、账号、记忆、persona）与 shared_prefs/*.xml 拷过去（不拷 bin/backends/bridge.env/cli.pid），只在真拷成功后才落 marker，并在每次 refreshRuntime 重试（自改版新 uid 尚未授 Root 时首次启动会失败，授完 Root 回来能补上并提示重开）；3) PhoneCtlInstaller 生成的 phone-ctl 里 SELF_PKG/SELF_ACT 改为按运行时真实包名（selfdev 下不再写死主版包名）；AGENTS.md 补「自改版」用法。已产物验证 package=com.agyapp.client.selfdev / label=AGY 自改，装机运行正常并已从主版同步会话 — `9505b62`
- 构建硬限流（防把手机吃满）：build_mem.sh 加 taskset 绑后 4 核（nproc<6 时后 2 核）+ nice 19 + ionice idle + --max-workers=1；gradle.properties 的 Gradle/Kotlin daemon 都加 -XX:ActiveProcessorCount=2、org.gradle.workers.max=1、org.gradle.priority=low；AGENTS.md 构建入口改用 /data/local/tmp/agyapp-build.sh 并记挂载叠层坑。根因清理：Eta rootfs 的挂载被反复叠挂到 7.3 万条 mountinfo（mount 报 No space left on device、整机卡），用 MNT_DETACH 清到 191→现 479，agyapp-build.sh 探针失效时先 dedup（umount -l 旧层）再重挂。实测 nice=19、cpus=4-7 生效，构建 225s 成功 — `76ca5b7`
- 切回 Codex 后模型选错 + 额度刷不出来的修复：1) ensureSession 的模型归属判断改用「进入前的 session.backend」（原代码解析出 sid 后立刻把 session.backend 改成当前后端，导致切回 Codex 时拿旧后端的 session.model 去比 Codex 模型表，不在表里又回落到后端默认，表现为模型选择错误）；2) 切后端时在途请求竞态：ensureSession 在请求返回后核对 Backends.activeId 已变就丢弃结果、models 更新回调里核对 backendId、applyModelList 只对 agy、ago 额度只写缓存不改 UI，避免旧后端的模型表/额度串进新后端；3) 额度刷新改走已连着的 codex-acp 的 ACP 方法 quota/status（复用同一 codex app-server 的账号限额，秒回不另起进程），并监听 quota/status_update 通知实时更新，acpQuotaStatus 解析 pools→QuotaDetail（usedPercent 折算剩余）；switching 后不再并排 ioPool 刷新，改为 warmupAcp(refreshQuota=true) 等 ACP 连上再刷；回退的独立 codex app-server 查询超时 25s→45s；4) 非 agy 后端的 initialize/session new|load 超时 30/20s→45s（codex app-server 冷启动要拉模型表/同步插件/连 MCP，网络差时 20s 必超时，表现为要等很久才恢复）；5) /data/local/tmp/agyapp-build.sh 改为 mount --make-rprivate + busybox umount -l 一次清掉该路径所有叠挂层（之前 dedup 没清干净、还沿 peer group 传播，导致挂载又涨到千条/看不到 /workspace），现在每次只留 1 层 — `2829eff`
- 切后端（Codex ↔ Antigravity）不丢上下文：Session 新增 backendSessions / backendModels（backendId → 各自的 ACP sessionId / modelId，落盘到会话 JSON）；ensureSession 按当前后端取各自存的 sessionId 决定 session/load 或 session/new（旧数据没 map 时仅在会话本来就属于当前后端才沿用 agyId），load 失效只清当前后端那一条死指针，成功后写回 backendSessions 并 save()；模型选择也按后端记进会话（ensureSession 与 pickModel 都写 backendModels，select 时优先取当前后端的记录）。根因：以前只有一个 agyId/session.model 字段，切到 Codex 会覆盖 agy 的会话 id 与模型，切回 agy 只能新建会话、上下文全丢 — `43a6abb`
- 统一各后端「切回来能续上上下文」（4 条一起做）：1) Session 新增 cwdHost：会话第一次建 ACP 会话时的工作区路径钉住并落盘，之后 session/load 永远用同一 cwd（修 Claude/Gemini/Qwen/Pi 按 cwd 分目录存会话、换工作区就找不到）；2) 空会话不持久化 backendSessions：只有真的发过用户消息（runPrompt 里 ensureSession 成功后、或在 ensureSession 里检测到已有 User turn）才把 sid 记进 backendSessions 并占租约，避免 Codex 没 rollout 文件的空壳 thread 重启后 load 必失败（no rollout found）；3) 新增 SessionLease：/data/local/tmp/agy/backend-session-locks/<backend>__<sid>.lock 写「包名 pid」租约（经 su 读写），load 前 heldByOther 检查——被另一个活实例（主版/自改版）占着就直接新建不去抢，切后端/停 ACP/kill 时 releaseAllOwned，启动时 purgeStale 清死进程残留；4) load 失败按错误分类（loadFailurePlan）：thread_active_writer / already has an active writer / in use by another Codex client → 先 killOwnAcpProcesses 清本机残留 ACP 进程再 load 重试一次，仍失败才新建；no rollout / Session not found / 超时 → 直接新建。实测装机后 lock 文件已生成（codex__01a29cc7….lock 内容 “com.agyapp.client 25718”） — `7debd68`
- 内嵌 WebView 可视化提示链路修复（每轮注入+硬约束+AGENTS.md v2）+ 内嵌 WebView 渲染 — `1918aaf`
- 消息内联卡片统一到 COUI 规范（WebView/代码块/表格/引用/公式/图片） — `c46d383`
- 内联卡片动作改轻量文字链，去掉胶囊按钮 — `6f3d22e`
- 表格按内容宽度排版并支持横向滚动，WebView 允许横滚，卡片标题左对齐 — `239b791`
- 表格加列间竖线 — `2983ca3`
- 修复对话自动滚动：区分程序滚动、滚到真底部、用户上滑不再被拉回 — `11cdd7d`
- 性能优化：流式重组与正则节流、Markdown 自适应采样、WebView/工具卡细节 — `a780e8a`
- 原生卡片：callout/compare/sources 围栏解析与 COUI 渲染 — `8039b5d`
- 生成式 UI 第一批：```ui 卡片 JSON 协议与渲染器 + 10 种核心卡片 — `6a76fa6`
- 生成式 UI 第二批：chart/table/prediction/research/evidence/proscons/decision/workflow/dashboard 原生渲染 — `e4d9b73`
- 生成式 UI 第三批：profile/feature/recommendation/code/file/media/calendar/map/form/bento — `afbe642`
- 生成式 UI 第四批：布局引擎、```ui 提示词与协议文档 — `3c436fc`
- 裸 HTML 自动包成 webview 卡片 + 提示词禁止裸写 HTML — `fc65cdf`
- 修复行内 ``` 围栏错位 + webview HTML 的 <\/ 反转义 — `b0df97d`
- 卡片观感：WebView 深色适配+标题、ui 表格按内容列宽、卡片头单行、提示词优先 ui 卡 — `b8052de`
- 卡片收藏：持久化收藏 + 收藏页 + 抽屉入口 — `4da3818`
- WebView 卡片：深色模式色彩矫正 + 按实测内容高度展开 — `184999f`
- 提示词策略单一来源 PromptPolicy：时间线/流程优先 HTML 彩色时间线，三处提示词统一插值（AGENTS.md v7） — `8f5d764`
- WebView 卡片滑动修复：纵向拖动直接驱动聊天列表 dispatchRawDelta — `eb9db35`
- WebView 卡片嵌套滚动：内部先上下滑，到边再滚聊天列表 — `32448ee`
- WebView 卡片「放大」改为全屏二级页面（WebViewZoomScreen），去掉内联展开 — `4e175c7`
- 卡片分享改为图片分享 + 复制文本可读化 + 来源链接限 scheme + 启动即升级 AGENTS.md — `d90abd4`
- 卡片交互补齐：表单提交回传、收藏来源+搜索筛选批量删、原生块收藏入口 — `757f3fc`
- WebView 卡片：裁切提示+嵌套惯性；放大页字号缩放与复制原文 — `aeeebff`
- 提示词按场景注入 + ECharts/Chart.js 本地 assets 离线加载 — `3b0c2b9`
- render_cards MCP 工具化 + AiCards 拆分为 5 文件 + 解析层单元测试 — `bdd7b2a`
- 卡片分享截图铺不透明底色（修复深色主题白字消失） — `f3006f7`
- 收藏/放大页顶栏模糊（内容滚入顶栏下）、CDN 重写顺序修复、LocalMcpServer 协议测试、md 块分享与表单持久化 — `d70daab`
- 放大页恢复顶栏下方布局（撤掉 WebView 叠层与 body padding 注入），修复滚动不顺 — `175d020`
- COUI 观感统一：卡头统一(标题/收藏+⋯菜单)、主色收敛、ui表竖线、---分隔线、顶栏渐隐调柔 — `3a5ea5a`
- 修复 ui 卡片底铺：按圆角轮廓 drawOutline（修直角/外凸） — `75b93eb`
- 修复卡片绘制 StackOverflowError 闪退：轮廓改在 record 外用显式 Density 预计算 — `cdb2302`
- 构建提速：新增 dev 不压缩包、开启 configuration-cache、workers.max=2 — `82bb5e4`
- build_mem.sh 命令行 --max-workers 1→2（让 gradle.properties 的 workers.max=2 真正生效） — `80fe086`
- WebView 卡片：内容高自动适配、测高校准、底部圆角裁切 — `6de8f28`
- WebView 卡片根因修复：测高 CSS px==dp 不再除 density、内容加 16dp COUI 内距（不贴边） — `bdf4255`
- 放大页：去掉 COUI Scaffold 逐帧 backdrop 录制（修滑动不跟手）+ HTML backdrop-filter 顶栏真模糊 — `5d7d2db`
- 放大页补不透明页面底色（修透明透出聊天、像真二级页） — `2ff5261`
- 放大页：修 CSS 单位错(模糊条/留白 3 倍大)、顶栏改回 COUI TopAppBar、模糊降负载 — `3e152fa`
- 放大页：滚动时关 backdrop-filter 修滑动卡住，停手后恢复顶栏模糊 — `bcdf253`
- 放大页改用 COUI 原生滚动与原生顶栏模糊（LazyColumn + 不可滚 WebView + Scaffold backdrop） — `0f59f05`
- 放大页：WebView 加 pointerInteropFilter 把纵向手势交还给 LazyColumn（修滑不动） — `e32fbe1`
- 修一卡一卡根因：pointerInteropFilter 局部坐标随节点滚动污染位移，按 dispatchRawDelta 实际消费量补偿（放大页+聊天卡） — `2802059`
- 放大页观感：顶栏动作收进 ⋯ 菜单、浅色下 HTML 淡色文字加深(LIGHT_DIM_JS) — `094f19a`
- 修一卡一卡真因：改用 rawY 屏幕坐标算手势位移（弃 scrollCarry，同帧多 MOVE 会算错）；放大页补 fling — `38dc125`
- WebView 注入 CSS：去掉点击/聚焦/选中产生的蓝色框（tap-highlight/focus outline/selection） — `d413fd9`
- COUI 卡片观感：提示词加 COUI HTML 规范 + 客户端注入 COUI 化覆盖 CSS — `5f551cc`
- 修滑不动根因：pointerInteropFilter 的 rawY 实为局部 y，改用 nodeTop+ev.y 还原手指屏幕坐标（放大页+聊天卡） — `be43f6a`
- 接入 COUI 未用组件第一批：icon.Icon 全局替换、ProgressBar、Chip/ChipTabRow、Footer、TextFieldSelector、CollapsingTopAppBar、Fab — `3bf7b08`
- 接入 COUI 未用组件第二批：WheelPicker/CalendarPicker、FloatingToolbar、NavigationBar、LoadingDialog、TopAppBarSearch、couiGlassPanel、Metaball — `7a73a1c`
- 修 PtyJanitor 脚本死循环：排除脚本自身 PID/PPID、grep 排除自身、tr 加 timeout（防读已消失 /proc cmdline 空转 90% CPU） — `d22e564`
- 修数学公式 LaTeX：支持 \boxed 等命令（不再把 boxed 当正文输出）+ 块级 Boxed 节点 + 单测 — `bcd1634`
- (browser) remove: 删除内置浏览器功能（页面、入口、菜单项与相关文案） — `af43863`
- (terminal) style: 终端页视觉重做（卡片分层、胶囊快捷命令、紧凑输入行） — `c6fe30b`

</details>
