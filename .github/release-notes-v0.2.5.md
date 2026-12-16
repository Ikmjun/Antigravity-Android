## agyapp v0.2.5

Android 端 Google Antigravity CLI 原生客户端。

### 下载哪个？

| 文件 | 大小 | 说明 |
|---|---|---|
| **`app-fast.apk`** ⭐ **推荐** | ~13 MB | 正式使用选这个，体积小、更流畅 |
| `app-debug.apk` | ~37 MB | 调试包，仅供排查问题 |
| `SHA256SUMS.txt` | — | 校验和 |

> ⚠️ 两个包均使用 **Android Debug 证书**签名，仅供测试，请勿用于正式分发。

### 使用前提

- 首次启动需下载 Antigravity 运行时（约 33 MB，解压后 ~242 MB）
- **免 Root 模式必须先装 [Shizuku](https://shizuku.rikka.app/) 并保持运行**，否则 agent 无法启动
- Root 模式无此要求
- 后台虚拟屏需要无障碍权限（悬浮窗预览、手势注入）

---

### 新增

**后台虚拟屏 + 实时预览悬浮窗**

从 Eta 移植了完整的虚拟屏能力：agent 可以在后台虚拟屏里操作手机，不占用你正在用的物理主屏。配套的实时预览悬浮窗支持展开/收起双形态（展开看画面，收起成 48×86dp 贴边胶囊并 1.6s 自动侧边停放）、materialize 动画与屏幕圆角适配、拖动跟手、红色关闭键。对话/任务结束后自动隐藏悬浮窗并释放虚拟屏；虚拟屏开关现在只是配置项，冷启动不再自动弹出屏幕，由 agent 或你手动触发。

**定时任务整套重做**

定时任务从旧的 Cron 表达式升级为独立的全屏任务页：

- **执行链路**：AlarmManager 只挂最早的一个精确闹钟，触发后由前台服务保活并在后台会话跑 CLI；升级安装、强行停止、重启后自动补回日程；连续失败 5 次自动停用
- **两种会话模式**：每次新建归档会话，或复用任务专属会话
- **投递方式**：每次都通知 / 只在有变化或失败时通知 / 静默（仅失败通知）
- **编辑页**：开关与删除、一次性任务的触发时间（±1 天/±1 小时/±15 分钟微调）、每周选日（7 颗按钮多选）、2×3 时间按钮布局
- 删除旧的 Cron 表达式体系（`CronScheduler` / `CronReceiver` / 旧对话框）

**长期记忆库管理**

设置里新增记忆库完整管理：容量概览、总开关、注入字数上限（COUI Slider）、分类标签，以及记忆文件编辑/新增的二级页面。

**模型选择器增强**

- 新增「自动默认（Antigravity 推荐）」入口与刷新按钮
- 新增 Orchestrator 双模型配置卡片（Planner / Executor 分档选择）
- 选中档位与卡片对比度优化，去掉了未选中卡片的生硬边框
- 修正家族能力标注：**Carbon = 深度推理**（官方定位最深的长程推理），**Hydrogen = 极速响应**（日常快速执行）

**Markdown 数学公式原生渲染**

块级 `$$...$$` / `\[...\]` 与行内 `$...$` / `\(...\)` 全部识别：`\frac` 真假分数上下叠排、`\sqrt` 带顶线、嵌套递归、上下标用 BaselineShift、常见希腊字母/关系/集合/箭头/∑∏∫ 符号表；公式放进圆角卡片居中展示、超长可横向滚动、点击复制 LaTeX 原文。

**工具调用轨迹重做**

中文化显示、状态色点、连续同类步骤折叠；时间线改 1dp 细线从顶贯到底，头行改为「✓ / ● / ! 已执行 N 步」（运行中 ●、失败 !、成功 ✓），思考卡与工具卡改用 COUI 卡片容器并对齐标题字号；**任务执行过程中工具轨迹自动收起到头卡**，不再平铺刷屏。

**全局动效升级**

导航切换升级为 COUI 视差转场（targetContentZIndex 修正，返回不再遮挡）、统一弹簧展开与箭头旋转动效。

**其他小改动**

- 草稿离开即存
- 抽屉底部多账号快切提示
- 虚拟屏悬浮窗贴边隐身唤醒

### 性能优化

- **ACP 进程预热**：回到前台就在后台启动 ACP 并 `initialize`，不再等第一条消息才冷启动；空闲回收阈值 60s → **300s**（省电模式 20s → 120s）
- **发送链路不阻塞主线程**：点击发送立刻上屏气泡，记忆读取、附件转码/压缩、工作区文档检查全部下沉后台线程；Git 快照与 prompt 发送并行
- **流式刷新 50ms → 100ms**，锁内只做长度判断与拷贝；Markdown 流式解析采样阈值 4000 → **800 字**
- 每帧全文扫描加短路（图片路径正则、错误识别）
- 流式滚动合并节流（conflate + 80ms）
- ACP 读线程与 JSON 解析/派发解耦（独立工作线程），工具输出图片解码移到 IO 线程池
- 同一 ACP 会话不重复 `session/set_model`
- 输入法避让改用 `rememberCouiImeInsets()`，替代裸 `imePadding()`

### 修复

- 图片消息不再显示「（图片）」占位文字，缩略图按原比例放大
- 虚拟屏：冷启动误创建、`/vdisplay/status` 误报、ProGuard 保留入口类、悬浮窗阴影暗角、拖动抖动、展开/收起抖动与阈值、位置/尺寸解耦
- 模型选择器：BottomSheet 内多余 `verticalScroll` 导致的闪退
- 定时任务：`SegmentedControl` 传 −1 的闪退；分段控件截断；任务页样式按 COUI 规范拆分
- 视差转场透底重影与返回遮挡

### 已知限制

- 悬浮窗预览与手势注入依赖无障碍服务权限，首次使用需按引导开启

---

### 完整变更（开发者）

<details><summary>本版提交（46）</summary>

- ui(chat): 思考卡/工具卡改用 COUI 容器并对齐字号，执行中自动收起工具轨迹 — `187dc53`
- fix(model-picker): 修正 Carbon/Hydrogen 能力标注——Carbon 深度推理，Hydrogen 极速响应 — `3a4ccba`
- perf: ACP 前台预热、发送链路异步化、流式降频与读线程减负 — `f3661ad`
- ui(chat): 工具执行轨迹降噪——弱化成功态、连续细线时间线、收紧密度 — `1846e99`
- fix(vdisp): 冷启动不再自动创建虚拟屏 — `1954871`
- fix(chat): 图片消息不再显示「（图片）」占位文字，缩略图按原比例放大 — `5b30b94`
- feat(markdown): 原生 Compose 数学渲染——定界符、上下标、真分数与符号表 — `b4e75c7`
- fix(cron-ui): 补齐任务开关/删除、一次性触发时间与每周选日 — `82864a3`
- fix(model-picker): 移除 BottomSheet 内多余 verticalScroll 避免嵌套无限高度闪退 — `cfb0d8b`
- feat(model-picker): 补充自动默认、刷新与 Orchestrator 双模型配置卡片，并修复切号伴随凭证 — `f93400c`
- ui(model-picker): 提升选中档位与卡片对比度，去除未选中卡片生硬边框 — `aadf130`
- fix(vdisp): 对话/任务结束后自动隐藏悬浮窗并释放虚拟屏（手动接管时保留） — `0e75fb7`
- ui(vdisp): 移除悬浮窗周边阴影，避免窗口边缘裁切产生暗角 — `1a45129`
- fix(vdisp): 悬浮窗拖动改用 MotionEvent.rawX/rawY 屏幕绝对坐标，彻底根治抖动 — `fc86c7d`
- fix(vdisp): 悬浮窗拖动改用 downPos 锚定，消除局部坐标反馈抖动 — `9dc39af`
- fix(motion): 设置子页补齐不透明背景色，消除视差转场透底重影 — `e4196d8`
- fix(motion): 修正视差转场 targetContentZIndex 避免返回时背景页遮挡前景页 — `64474aa`
- ui(motion): 全局导航升级为 COUI 视差转场，统一弹簧展开与箭头旋转动效 — `a44538d`
- ui(chat): 工具调用时间线中文化、路径命令精简、状态色点与连续同类步骤折叠 — `fe47c7d`
- feat(ux): 草稿离开即存、虚拟屏悬浮窗贴边隐身唤醒、抽屉底部多账号快切提示 — `c04c8aa`
- ui(coui): 清理 Material3 残留并把长文本与多字段表单弹窗升级为 COUI 二级页 — `e1311c8`
- ui(memory): 美化编辑记忆文件与新增记忆二级页排版与标签样式 — `4b0a8da`
- ui(memory): 注入字数上限改用 COUI Slider，拆分记忆管理分组修复底色 — `f8d3845`
- feat(memory): 长期记忆库支持容量概览、原生开关、字数档位、二级编辑页与分类标签 — `fbcca37`
- ui(settings): 优化子代理页文案、空态引导与刷新操作 — `b52f2ca`
- fix(cron): 修复运行时间双行 SegmentedControl 传 -1 导致闪退，改用 2x3 COUI 按钮 — `8f3f12d`
- ui(cron): 定时任务编辑页按 COUI 规范拆分为独立 Group/Item 并解决分段控件截断 — `07f7ab0`
- ui(cron): 定时任务编辑由弹窗改为全屏二级页面 — `e27017f`
- fix(scheduled): 定时任务入口一律进任务页，清掉旧的 Cron 表达式体系 — `2fc327e`
- feat(scheduled): 定时任务补上执行链路 — `f73a90f`
- fix(vdisp): 彻底解耦悬浮窗位置与尺寸更新，消除展开/收起左右抖动 — `06c0d94`
- fix(vdisp): 修正 VirtualDisplayOverlayHost 中 layoutParams 作用域遮蔽与 RoundedCorner 列表遍历 — `c665c7f`
- fix(vdisp): 后台虚拟屏开关改为纯配置项，由 agent 侧按需创建并尊重开关 — `27f55bb`
- feat(vdisp): 收起态改用 Eta 精确 48x86dp 规格并增加 1.6s 自动侧边停放 — `99d3ceb`
- feat(vdisp): 接入全屏 materialize 过渡动画与屏幕圆角适配 — `52f710c`
- fix(vdisp): 修复悬浮窗展开/收起动画阈值、缩放、圆角、按压反馈与窗口尺寸联动 — `b5a0eac`
- fix(vdisp): 虚拟屏名称与 ContentProvider 调试 tag 改为 AgyAppVirtualDisplay — `1182d63`
- fix(vdisp): 释放时等待子进程退出与 display 销毁校验，重建前串行等待上次清理 — `1a71a3f`
- fix(vdisp): 虚拟屏启动移至后台线程并增加启动中状态防重入 — `c7e7421`
- feat(vdisp): 悬浮窗支持展开与贴边收起双形态及红色关闭顺序收尾 — `616db34`
- feat(vdisp): 移植 Eta 虚拟屏实时预览悬浮窗并补齐无障碍手势权限 — `7cef27f`
- fix(vdisp): 修正 /vdisplay/status 将 DEFAULT_DISPLAY(0) 误报为 ON 的问题 — `4c4451d`
- fix(vdisp): ProGuard 保留 app_process 入口类 VirtualDisplayCommandMain — `bf0b1ba`
- feat(vdisp): 接线 VirtualDisplayManager / Sheet / Bridge / PhoneCtl 并移植 3 个单元测试 — `4f7d5f3`
- fix(vdisp): 修正 SurfaceProvider 导出与权限声明，共享 RootShellProcess 实例 — `1d86777`
- feat(vdisp): 移植 Eta 虚拟屏核心并补齐基础设施（SurfaceProvider / RootShellProcess / 无障碍手势） — `30c3d24`

</details>
