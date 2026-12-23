## agyapp v0.4.0

Android 端 Google Antigravity CLI 原生客户端。

### 下载哪个？

| 文件 | 大小 | 说明 |
|---|---|---|
| **`app-fast.apk`** ⭐ **推荐** | ~12 MB | 正式使用选这个，体积小、更流畅 |
| `app-debug.apk` | ~24 MB | 调试包，仅供排查问题 |
| `SHA256SUMS.txt` | — | 校验和 |

> ⚠️ 两个包使用同一把固定 Android Debug 证书签名（`d0780cbf…`），仅供测试。
> 证书自 v0.2.7 起固定，v0.3.0 → v0.4.0 可直接覆盖安装，不用卸载。

### 使用前提

- 首次启动需下载 Antigravity 运行时（约 33 MB，解压后 ~242 MB）
- **免 Root 模式必须先装 [Shizuku](https://shizuku.rikka.app/) 并保持运行**，否则 agent 无法启动
- Root 模式无此要求
- 后台虚拟屏需要无障碍权限（悬浮窗预览、手势注入）
- 多 AI 后端（Codex / Claude Code / Gemini CLI / OpenCode / Qwen Code / Pi）需先安装各自 CLI 适配器，可在设置 → AI 后端里按需安装

---

### 新增

**生成式 UI 卡片**
- 支持 ` ```ui ` 围栏卡片（JSON 协议），内置 30 种卡片：statistic / chart / table / comparison / timeline / form / profile / feature / recommendation / code / file / media / calendar / map / bento / dashboard 等，原生渲染
- 卡片收藏：持久化收藏列表 + 收藏页 + 抽屉入口，支持来源筛选、搜索与批量删除
- 卡片交互：表单提交回传、代码/文件/媒体/表格等卡片菜单、「放大」全屏二级页面（字号缩放、复制原文）
- 新增 `render_cards` MCP 工具，可让模型直接产出卡片
- 原生卡片扩展：callout / compare / sources 围栏解析与渲染；Markdown 表格竖线排版并支持横向滚动
- 卡片分享升级为图片分享（铺不透明底色），复制文本可读化，来源链接限制 scheme

**WebView 图表卡片**
- ` ```webview ` 围栏支持内嵌 HTML 可视化，裸 HTML 自动包成卡片
- ECharts / Chart.js 离线本地化（内置 assets），CDN 顺序修复
- 自动按内容高度展开、底部圆角裁切、深色模式色彩矫正
- COUI 风格覆盖 CSS（去点击蓝框、主色收敛、卡片头统一）
- 嵌套滚动：内部先上下滑，到边再滚聊天列表；放大页原生滚动 + 顶栏真模糊

**数学公式与 Markdown**
- LaTeX 支持 `\boxed`、分数、矩阵等命令，新增块级 Boxed 节点
- 行内围栏错位修复、webview HTML 反转义
- 消息内联卡片统一 COUI 规范，卡片动作改为轻量文字链

**多 AI 后端**
- 新增 6 个预设后端：Codex / Claude Code / Gemini CLI / OpenCode / Qwen Code / Pi，并支持自定义 ACP 命令
- 新增「自定义 OpenAI 兼容」后端：填 Base URL / API Key / 模型名直连 `/chat/completions`（流式），位于 设置 → AI 后端 的独立二级页
- 后端走 AGY 自己的独立 Linux 环境（Ubuntu 24.04），统一登录入口（API Key / 浏览器登录），未安装的适配器可一键自动安装并显示 npm 进度
- 模型列表与选择按后端隔离，支持 Codex 的 `[low]` 档位与 opencode 斜杠前缀模型；切换后端不丢上下文（各自会话 id 与模型落盘）
- 额度按当前后端同步显示：Antigravity / Codex（5 小时 + 每周）/ Claude（5 小时 + 每周）/ 其它后端显示不支持
- 非 agy 后端同样可调用 `phone-ctl` 与后台虚拟屏

**更新入口拆分**
- 应用更新移到「关于应用」：支持应用内下载 APK、拉起安装器、查看更新说明
- CLI 运行时更新移到「AI 后端」页：检查运行时更新 + 更新日志

**界面与体验**
- 设置页返回栈：返回时保留上一页滚动位置
- 终端页重做：卡片分层、快捷命令胶囊、清屏修复、Android Shell / Linux 切换
- 启动页：接入系统 SplashScreen + 自适应矢量圆角图标，保持到会话加载完成再退场；冷启动直接落在会话底部
- 收藏/取消收藏确认弹窗；全应用删除类确认弹窗与删除按钮统一 COUI 破坏性红色
- 拍照/相册点击前先申请系统运行时权限
- COUI-Kit 升级 17.0.3-alpha2，接入 ProgressBar / Chip / WheelPicker / CalendarPicker / FloatingToolbar / NavigationBar / TopAppBarSearch 等组件
- 提示词按场景注入，时间线/流程优先 HTML 彩色时间线；启动即升级 AGENTS.md 模板

### 修复

- WebView 卡片纵向手势与嵌套滚动（展开后上下滑动卡顿/一卡一卡），放大页 fling 补齐
- 对话自动滚动：区分程序滚动与用户上滑，滚到真底部不再被拉回
- Linux 独立环境磁盘占用显示错误（du / awk 转义与超时）
- PtyJanitor 脚本死循环（空转占用 CPU）
- 数学公式若干命令渲染异常
- 会话建立失败提示被输入栏遮挡
- 卡片绘制 StackOverflowError 闪退、圆角底铺直角/外凸
- 切后端后模型选错、额度刷不出来；Codex 续聊报「缺少 sessionId」；重新登录后掉线
- 虚拟屏点 × 关闭时同时停止正在跑的会话
- 「agy 运行时」行误跳更新日志；设置返回栈与滚动位置

### 性能

- Markdown 热路径正则预编译、组合期 remember、Lazy key / contentType 补齐
- 流式重组与正则节流、Markdown 自适应采样
- 构建内存与 CPU 占用降低（低优先级构建，增量 15 秒级）

### 测试

- 新增 Robolectric Compose UI 冒烟测试与多项单元测试（合计 80+ 用例）

### 说明

- 与 v0.3.0 兼容，可直接覆盖升级
- 移除内置浏览器功能（页面、入口与相关文案）
- 顶栏「更多」菜单移除「搜索当前对话」
- 自改版 `AGY 自改`（包名 `com.agyapp.client.selfdev`）可与主版共存，供自改调试使用
