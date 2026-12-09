# agyapp 施工单（合并版）

> 交给 FoldAgy 执行。工程 `/workspace/agyapp`，包名 `com.agyapp.client`。
> 分四段：P0 空壳修复 / P1 清理 / P2 行为说明 / P3 COUI 合规改造。
> 改完自己 `sh build.sh assembleDebug` 通过后交回构建方验证。

## P0 功能是真的存在，但从不触发

### P0-1 定时任务补调度器

现状：`AgySession` 有 `loadCronTasks/saveCronTasks/addCronTask/removeCronTask`，`SettingsScreen` 有增删 UI，全工程无 `AlarmManager`/`WorkManager`/任何定时器，任务永不执行。

1. 新增 `CronScheduler.kt`（object）：`parse(schedule)` 支持 `*`、`*/n`、`a,b`、`a-b`；`nextTrigger(schedule, from)` 本地时区算下一次；`schedule(ctx, task)` 用 `AlarmManager.setExactAndAllowWhileIdle(RTC_WAKEUP, next, pi)`，PendingIntent action 固定 `com.agyapp.client.CRON_FIRE`、`requestCode = task.id.hashCode()`，set 前先 cancel；`rescheduleAll(ctx)`、`onFired(ctx, taskId)`（写回 `lastRunAt` 后重排）。
2. 新增 `CronReceiver`（`exported=false`）：`onReceive` 启 `RunService`（已存在）并交 `task.prompt`；进程内已有 `AgySession`（`AgyApp` 单例）则复用它新建会话 `send(prompt, emptyList())`；否则存 `pending_cron.json` 等 Application 起来消费。
3. 同一 `taskId` 59 秒内不重复执行。
4. `BootReceiver` 调 `CronScheduler.rescheduleAll()`。
5. Manifest 加 `SCHEDULE_EXACT_ALARM`（或 `USE_EXACT_ALARM`）；运行时 `canScheduleExactAlarms()` 为 false 时降级 `setAndAllowWhileIdle` 并提示。
6. 设置页任务项补「下次：yyyy-MM-dd HH:mm」；删除/停用 cancel PendingIntent。

验收：建 `*/2 * * * * | 报一下现在的时间`，锁屏等 2 分钟自动开新会话执行；重启手机后任务仍在；不双触发。

### P0-2 Skills 启用/禁用要么做实，要么摘掉 UI

现状：`toggleSkill()` 只写 prefs 与 `settings.json` 的 `disabledSkills`，而 `antigravity` 二进制里该字符串 0 命中，CLI 不读。

方案 A（优先）：禁用时用 su 把 `$HOME/.gemini/antigravity-cli/builtin/skills/<name>` 移到 `<filesDir>/skills-disabled/<name>`，启用时移回；操作后 ACP 断线重连（`initialize` → `session/new`）才生效，UI 提示「已生效，需重连」；`scanSkills()` 读真实目录。
方案 B：删掉开关交互，只留只读列表 + footer「技能启用由运行时自身管理」。

### P0-3 BootReceiver 名不副实

`onReceive` 只有 `Log.i`，且 `exported=true` 无保护。`exported` 改 `false`；补齐 `CronScheduler.rescheduleAll()` + 恢复未完成会话，或连同 `RECEIVE_BOOT_COMPLETED` 权限一并删除。

## P1 清理

- `VirtualDisplayManager.updateCurrentApp()` 与 `captureLatestBitmap()` 无调用点（虚拟屏应用名走 `refreshCurrentAppLabel`），删除。
- `syncCliSettingsToDisk()` 里 `approvalMode`（`toolPermission` 的重复写法）与 `proxyUrl`（CLI 二进制 0 命中，真正生效的是 `proxyEnvPrefix()` 注入的 `HTTPS_PROXY`）两个 `root.put` 删掉。

## P2 行为说明

角色与长期记忆只在**新会话首轮**注入（`if (isFirstTurn)`）：顶栏角色胶囊切换后 Toast「已切换到 X，新会话生效」；设置 → 对话与记忆 顶部加同样说明；可选加「应用到当前会话」按钮。

## P3 COUI 合规改造

判定基准（COUI-Kit 源码实际值）：

| Token | 值 |
|---|---|
| `TopBar` | 18sp / sans-serif-medium / 550 |
| `HomeTitle` | 40sp / semibold / 700 |
| `ItemTitle` / `ItemSummary` / `ItemValue` | 16sp·500 / 13sp·400 / 14sp（dp 固定） |
| `GroupTitle` / `GroupFooter` | 12sp·500 / 12sp·400 |
| `SheetTitle` | 18sp·550，单行省略 |
| Group 容器 | `CouiShape(24.dp, 3f)`，左右 16dp |
| Group 标题 | 水平 padding 32dp（比卡片再缩 16dp） |
| Item 行 | 最小高 48dp，内边距 16/10dp，图标 24dp + 16dp 间距 |
| Divider | 高 0.33dp |
| Switch | 44×24dp 胶囊 |

**P3-1 顶栏标题（已作废）**：用户确认「固定大标题、不随滚动折叠」是正确的设计，不要改回 18sp。统一按 P13 的 `ScreenTitleStyle`（30sp / SemiBold）执行，其他页面标题也引用同一 token，避免各处字号不一致。

**P3-2 图标**：「⧉ 复制」「✎ 编辑」「↻ 重新生成」是 Unicode 字符，换 `CouiIcons.Outlined.ContentCopy` / `Edit` / `Refresh`；输入栏 `+` 若是 Material 粗线图标换 `CouiIcons.Outlined.Add`。全局禁止字符图标。

**P3-3 描边与圆角**：快捷指令胶囊、消息操作 chip、抽屉搜索框的 `border(1.dp, cs.outlineVariant, ...)` 全部去掉，改 `cs.card`/`surfaceContainer` 填充；圆角收敛为 24（面板/卡片/气泡）、16（胶囊/按钮）、12（小标签）；一律 `CouiShape(r, 3f)`。

**P3-4 颜色**：`Color(0xFFE53935)` 在 `ChatScreen` 8 处、`SettingsScreen` 6 处，另有 `0xFF4CAF50`、`0xFFFFB300`、`0xFFFF9800`、`0xFF9C27B0`、`0xFF5C6BC0`。红改 `cs.error`/`onErrorContainer`，其余收进 `Theme.kt` 命名 token 或改 `cs.accent`/`onSurfaceVariant`。目标：两文件只剩纯黑/纯白/透明蒙层。

**P3-5 列表项**：`SettingsScreen.SettingItem`（约 1219 行）title 加 `maxLines=1, Ellipsis`，trailing 值同样单行；长内容（`读取中… · G 63% · C 78%`）移到 `summary`（13sp）；`Group` 标题水平 padding 32dp；可点击项统一带 `›`。

**P3-6 抽屉**：会话项内平铺的「置顶/归档/改名/分支/删除」改为右侧 `⋯` 或长按 → BottomSheet/菜单，每项行高 ≥48dp、用 `Item` 样式；删除项 `cs.error`；「新对话」不要用 `accent 12%` 色块，改 `Item`（图标 + ItemTitle）或 COUI `Button`（Primary）；底部「设置」与顶部圆钮统一按钮语言。

**P3-7 输入栏**：模型名点击直接开 `ModelPickerSheet`（档位已在内），删掉独立 `≡ Low` 胶囊；圆环数字 ≥12sp、轨道 alpha 0.35、`0%` 不显示；元素间距 8dp 且与输入框左内边距对齐。

**P3-8 运行状态**：「停止」三处（黑药丸/队列条/红色发送键）减到两处；黑药丸删除或改 `cs.inverseSurface` 的 Snackbar 样式，不要黄色按钮；队列条改 `errorContainer` 底 + `onErrorContainer` 字；发送键按 `MessageInputBar` trailing 规范（透明底图标）；快捷指令行运行中保留占位，消除 `if (!s.running && input.text.isEmpty())` 造成的底栏高度跳变。

### P3-9 设置页「扩展与任务」拆成三个独立子页（方案 A，已定稿）

现状（截图为证）：`扩展与任务` 一组三行 —— Skills `17 个 ›`、MCP 服务 `0 个 ›`、定时任务 `0 个 ›`，
三行的 `onClick` 全是 `page = SettingsPage.Extensions`，点哪一行都进同一屏。有箭头却没有独立去向，属于假导航。

按方案 A 执行，不做合并，也不要保留旧的 Extensions 页：

1. `SettingsPage` 枚举（`SettingsScreen.kt:76`）新增三项：`Skills("Skills")`、`Mcp("MCP 服务")`、`Cron("定时任务")`。
2. 首页三行 onClick 改为 `page = SettingsPage.Skills` / `SettingsPage.Mcp` / `SettingsPage.Cron`；
   Skills 与 MCP 两行保留 `s.refreshExtras()`。
3. 把原 `SettingsPage.Extensions` 页（约 554–630 行）的三段拆成三个独立页：
   - `Skills` 页：`Group("内置 Skills（n）")` + 列表项（名字 + 启用开关或只读说明，按 P0-2 的结论决定）+ footer 说明；
   - `Mcp` 页：`Group("MCP 服务")` + 列表项（移除）+ 「添加 MCP 服务」；
   - `Cron` 页：`Group("定时任务（n）")` + 每项显示「下次：yyyy-MM-dd HH:mm」+ 删除 + 「添加定时任务」。
4. 删除 `SettingsPage.Extensions` 枚举值与整页分支，避免两套入口和死代码。
5. 返回逻辑不动：沿用现有 `BackHandler`（`page != Home` → Home）与 TopAppBar 的 `page.title`，三个新页自动拿到正确标题。
6. 箭头移出 `value`：改用 `Item` 的 `trailing` 槽放 `CouiIcons.Outlined.ChevronRight`（16dp、`cs.onSurfaceVariant`）。
7. 空态：数量为 0 时 value 写「未配置」且不显示箭头，点击直接打开对应「添加」对话框。
8. 字形：value 用纯数字或 `n 项`，不用「个」（14sp 下竖笔过短，截图看起来像 `↑`）。
9. 分隔：三行仍在同一张卡里，保留 `Divider`（0.33dp、`startIndent` 与 Item 文字左对齐 16dp），不要拆成三张卡。
10. 顺带把其余 9 处 `" ›"` 文本拼接改掉（当前模型、角色预设、长期记忆、主题外观、工作区、网络代理、
    权限健康体检、备份与更新、诊断），统一走 `trailing` 图标。

验收：点 Skills / MCP 服务 / 定时任务分别进入三个页面，标题分别为「Skills」「MCP 服务」「定时任务」；
Back 一次回设置主页；`SettingsScreen.kt` 里 `›` 字符出现次数为 0（只允许 ChatScreen 折叠箭头）。

### P3-10 健康体检卡片挤成竖排（Row 不换行）

现状（截图为证）：`PermissionHealthCard`（`SettingsScreen.kt:1158`）用
`Row(Modifier.fillMaxWidth())` 平铺 5 个 `Text` chip（无障碍 / 悬浮窗 / Root / Bridge / 运行时），
没有换行容器、chip 也没限 `maxLines`。5 个加起来超过卡片可用宽度（16dp 内边距后约 361dp），
最后一个「运行时」被压缩成每行一个字，竖着排下来，非常难看。

修法：

1. 换成 `FlowRow`（`androidx.compose.foundation.layout.FlowRow`）：
   `horizontalArrangement = Arrangement.spacedBy(6.dp)`、`verticalArrangement = Arrangement.spacedBy(6.dp)`、
   `Modifier.fillMaxWidth()`，宽度不够时自动换到第二行，禁止再出现竖排。
2. 每个 chip 的 `Text` 加 `maxLines = 1, softWrap = false`，字号保持 `GroupFooter` 12sp，内边距 8dp/4dp。
3. `✓` / `!` 是字符图标，按 P3-2 换成 `CouiIcons.Outlined.Check` / `Outlined.Warning`（14dp）+ 4dp 间距，
   chip 内部改 `Row(verticalAlignment = CenterVertically)`。
4. 颜色：`0xFF4CAF50`（3 处）与 `0xFFE53935`（6 处）都是硬编码。正常态改用 `cs.accent`（或新加 `cs.healthOk` token），
   异常态统一 `cs.error`，底色取对应色的 12% alpha。
5. `5/5` 保持 `GroupFooter`，右对齐不参与换行。
6. 同一处风险一并检查：`ChatScreen` 顶栏第二行也是 `Row` 平铺（自动 / 角色 / 虚拟屏），
   角色名较长时会同样挤压 —— 同样改 `FlowRow` 或给每个 `Text` 加 `maxLines = 1`。

验收：393dp 宽设备上 5 个 chip 排成两行以内、每项单行可读；深色主题下绿/红不再刺眼；
`PermissionHealthCard` 里 `Color(0xFF...)` 出现次数为 0。

### P3-11 侧滑抽屉没有动画（只有淡入淡出）

现状：`ChatScreen.kt:721`

```kotlin
AnimatedVisibility(
    visible = drawerOpen,
    enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)),
    exit = fadeOut(spring(stiffness = Spring.StiffnessMedium)),
) { DrawerContent(...) }
```

三个问题：①只有 alpha、没有位移，200ms 内几乎看不出动画；②`DrawerContent` 外层是 `fillMaxSize()`，
遮罩（`Color.Black 0.28`）与面板同层一起淡入，看起来是整屏闪一下，不是"蒙层压暗 + 面板滑入"；
③手势只用于阈值判定（`dragged > size.width * 0.25f`），没有把位移变成连续进度，所以不跟手、无回弹。

注意：**COUI-Kit 没有 Drawer 组件**（整个 `coui` 模块搜索 `drawer` 为 0 命中），只能自造，
但曲线与弹簧要用 COUI 自己的，不要引入 Material3 的 `ModalNavigationDrawer`。

改法：

1. **拆两层**，不要再让 `AnimatedVisibility` 包整个 `DrawerContent`：

   ```
   Box(Modifier.fillMaxSize()) {
       // 遮罩层：只做 alpha
       Box(Modifier.fillMaxSize()
           .background(Color.Black.copy(alpha = animAlpha))
           .clickable { drawerOpen = false })
       // 面板层：只做位移
       Box(Modifier
           .fillMaxHeight()
           .width(panelWidthDp)
           .offset { IntOffset(panelOffsetPx, 0) }) { DrawerContent(...) }
   }
   ```

   `DrawerContent` 内部结构不动，只把它的全屏遮罩拆出来。

2. **参数**（对齐 COS）：
   - 打开：面板从 `-panelWidth` 推进到 0，260ms，`CubicBezier(0.4f, 0f, 0.2f, 1f)`（COUI `navigation3/BackTransitions` 用的就是这条）。
   - 关闭：200ms，`CubicBezier(0.33f, 0f, 0.67f, 1f)`。
   - 遮罩：0 → 0.28，180ms，独立动画（不要与面板共用一个 spec）。
   - 面板宽度保持现在的约占屏宽 72%，右侧圆角用 `CouiShape(24.dp, 3f)`，不要 `RoundedCornerShape`。

3. **手势联动**（关键）：
   - 按下拖动时用 `progress = (dragged / panelWidth).coerceIn(0f, 1f)` 实时驱动
     `panelOffset = -panelWidth * (1f - progress)`、`animAlpha = 0.28f * progress`。
   - 松手按 `velocity` + `progress > 0.5` 决定开合，回弹用 COUI 自带的 `CouiSpring(1f, 0.001f)`
     （`coui/motion/CouiSpring.kt`），不要用默认 `spring()`。
   - 已有右滑关闭手势的话，同样接到 progress 上，不要二值跳变。

4. 关闭时不要出现闪烁：遮罩与面板分别动画，退出阶段先让遮罩淡出、面板同步滑出，避免整层 alpha 同时归零。

验收：点菜单按钮，面板从左侧滑入且遮罩渐暗（能看出位移）；按住面板右滑能跟手、松手回弹或关闭；
快速右滑一次可关；开合过程无整屏闪白/闪黑；抽屉右侧圆角是平滑 24dp。

### P3-12 顶栏左上角改为「更多」三点菜单（参照图 2）

现状：`ChatScreen.kt:288` 左上角是 `CouiIcons.Outlined.ListFilter`（三条横线），点击开抽屉；右上角是设置齿轮。

要求：

1. 左上角图标换 `CouiIcons.Outlined.More`（COUI 资源 `coui_more_outlined`，三点），
   点击弹出 **COUI 自带 `Menu`**（`com.itos.coui.menu.Menu`，items 用 `CouiMenuItem(value, text, icon)`），
   不要用 Material 的 `DropdownMenu`，也不自绘深色卡片 —— 图 2 只作排布参考（图标 + 文字、纵向三行、项高 ≥48dp）。
2. 菜单三项，顺序与图 2 一致：
   - **新建对话** → `s.newSession()`；图标 `CouiIcons.Outlined.AddCircle`
   - **打开终端** → 打开新增的终端页
   - **打开浏览器** → 打开新增的浏览器页
3. 图标：COUI 的 98 个图标里没有 terminal / browser / globe，二选一：
   - 加依赖 `androidx.compose.material:material-icons-extended`，用 `Icons.Outlined.Terminal`、`Icons.Outlined.Language`；
   - 或自绘两个 vector（Material 开源 path）放 `res/drawable`，用 `painterResource` 取。优先前者，代码更短。
4. 抽屉入口不能丢：保留「点标题开抽屉」与「左侧右滑开抽屉」（现有 `dragged` 手势），不再依赖左上角按钮。
5. **右上角设置齿轮保留**（去掉就进不了设置页），只改左上角。
6. 新增 `TerminalScreen`：`TopAppBar("终端")` + 命令输入 + 输出区（等宽字体、可滚动、可复制），
   执行走 `su -c`，超时 10s、输出上限 500 行、命令历史上下键。返回键退回聊天页。
7. 新增 `BrowserScreen`：`TopAppBar("浏览器")` + `WebView`（`javaScriptEnabled = true`、`domStorageEnabled = true`）
   + 底部地址栏 + 刷新；系统返回键先 `webView.canGoBack()` 回退网页，再退出页面。

验收：点左上角出现三项 COUI 菜单（圆角/阴影/动效走库默认）；新建对话能开新会话；终端页执行 `id` 有输出；
浏览器页能加载网页且返回键行为正确；左上角不再出现 `ListFilter` 图标；抽屉仍可点标题或右滑打开。

### P3-13 虚拟屏按需显示 + 补帧消费

现状（`VirtualDisplayManager.kt:78` `ensureStarted`）：

```kotlin
val targetSurface = previewSurface?.takeIf { it.isValid } ?: reader.surface
dm.createVirtualDisplay(DISPLAY_NAME, WIDTH, HEIGHT, densityDpi, targetSurface, flags)
```

不显示预览时虚拟屏的 surface 就是 `ImageReader.surface`，而全工程只有 `captureToFile` 与 `captureLatestBitmap`
两处 `acquireLatestImage()`（按需取一帧）。`MAX_IMAGES = 2` 的队列没有消费者持续清空，
虚拟屏内应用每帧写入 → 队列满 → 合成器被卡，表现为后台 App 掉帧、动画一顿一顿，截屏还可能拿到旧帧或黑帧。

要求：

1. **常驻消费回调**（不要轮询线程）：
   ```kotlin
   reader.setOnImageAvailableListener({ r ->
       r.acquireLatestImage()?.use { img -> /* 仅当有截图请求时才转 Bitmap，否则直接丢弃 */ }
   }, handler)
   ```
   每帧都取空队列，但只有 `captureToFile`/`captureLatestBitmap` 需要时才做 10MB 级拷贝；
   截屏改为读取消费回调里保存的最新帧，而不是现场 `acquireLatestImage`。

2. **显示只在展开的那一刻**：
   - 默认不 attach，虚拟屏由 ImageReader 静默接收（配合 1 的消费回调），后台正常跑；
   - 用户点顶栏「虚拟屏」胶囊 → 卡片展开 → `attachPreviewSurface(textureView.surface)`，开始实时预览；
   - 收起卡片 → `detachPreviewSurface()` 切回 `reader.surface`，预览停止，省电省 GPU。
   - `attachPreviewSurface`/`detachPreviewSurface` 里的 `vd.surface = ...` 放 IO/后台线程，不要在 UI 线程等 SurfaceFlinger。

3. **“显示的时刻”三入口**：
   - 手动点胶囊（已有）；
   - 需要投放主屏时 `moveToMainDisplay()`（已有）；
   - 新增 bridge `/vdisplay/show`：agent 主动要求时，设置 `s.virtualDisplayMode` 并让 UI 自动展开
     `VirtualDisplayOverlayCard`（通过一个 `showVdispCard` 的一次性事件，不要每帧触发）。

4. 尺寸不要写死 1080×2340：按 `DisplayMetrics` 取当前逻辑宽高并保持比例，折叠屏内屏（约 2448×2172）才不会变形；
   `ImageReader` 保持 `RGBA_8888` + `MAX_IMAGES = 2`，不要加多（每帧约 10MB）。

验收：开启虚拟屏但不展开卡片时，虚拟屏内的 App 动画流畅不卡顿；展开卡片立刻有实时画面、收起后预览停止；
`phone-ctl vdisplay` 截屏拿到的是最新帧（不是黑帧）；折叠屏内屏下画面不变形。

## P4 聊天页第二轮（截图复核）

> P3-1（顶栏字号）、P3-2（字符图标）、P3-3（描边与圆角）、P3-4（硬编码色）、P3-7（输入栏合并选择器、圆环）、
> P3-8（运行状态收敛）已经覆盖的项按原条目执行，这里只补截图里新暴露的问题，不要重复实现。

### P4-1 悬浮胶囊盖住顶栏第二行

`RunService.kt:179` 的前台悬浮 pill 是 `TYPE_APPLICATION_OVERLAY`（`Gravity.TOP or Gravity.START`），
浮在整个应用之上，y 正好压在顶栏第二行「自动 / 角色 / 虚拟屏」的位置，把三个入口遮住；左边缘还和
左上角 48dp 菜单按钮相切，截图上出现白色圆弧与按钮叠出的重影。

- 方案 A（推荐）：pill 改成应用内 Compose 浮层，跟随 `Scaffold` 布局，不再用系统 overlay；
  这样它不跨应用、不挡顶栏，也不需要拖拽。
- 方案 B（保留 overlay）：`lp.y` 下移到 `状态栏高度 + 顶栏高度 + 12dp` 之下，`lp.x` 至少 16dp；
  并在 `IslandScaffold` 的 topBar 里给底部留出 pill 高度的占位，避免遮挡。

### P4-2 输入栏是“两行结构”，输入区不明确

截图白框内第一行是占位「正在跑，可以继续排队…」，第二行才是 `+ / 模型名 / ≡ Low / 圆环 / 发送`，
用户看不出该点哪里输入，且框体有一圈 1px 灰描边（COUI 的 `MessageInputBar` 无描边、靠填充分层）。

- 改为单行结构：`[+ 图标] [可输入文本区域，weight 1f] [trailing 动作]`；
  占位文字放在文本区域内，不要单独占一行。
- 去掉 `border(1.dp, ...)`，用 `cs.surfaceContainer` / `cs.card` 填充。
- 高度压到 52–56dp（现在约 76dp），与 `MessageInputBar` 默认尺寸一致。

### P4-3 每条消息常驻「复制 / 编辑」

现在每轮消息下方固定显示 `⧉ 复制` `✎ 编辑`（用户侧）/ `↻ 重新生成`（助手侧），
1dp 描边胶囊，把对话流切成一段一段。

- 默认隐藏，改为长按消息（或点击消息右上角）时出现操作条；
- 助手侧同理，只保留「复制 / 重新生成」；
- 图标与文字按 P3-2 换 `CouiIcons`，样式按 P3-3 去描边。

### P4-4 助手消息排版与元信息格式

- 助手正文 22sp 粗体、无气泡，与用户 17sp 气泡不成体系。统一为 `ItemTitle`（16sp）正文，
  助手消息可不用气泡，但字号必须和用户消息一致。
- 元信息 `agy · 10k tok 思考 108` 中英混排且无单位，改为 `agy · 1.2k tokens · 思考 108 tokens`
  或 `agy · 上下文 10.2k · 思考 108`，两者选一种，全文统一。

### P4-5 「连接中」不属于消息流

`agy · 连接中` 现在是对话流里的一条（accent 蓝色），既打断阅读，又容易被当成可点链接。
且与底部「任务运行中」自相矛盾（到底在跑还是在断线）。

- 连接状态移到顶栏第二行（替代被遮挡的区域）或输入框上方一行，用 `ItemSummary` 13sp 灰色；
- 消息流里不要再插入状态文本。

### P4-6 气泡配色

用户气泡底色为浅蓝、文字纯黑（`Color.Black`），对比度过高。
改用 `cs.primaryContainer` 底 + `cs.onPrimaryContainer` 字；深浅主题都自动跟随。

### 验收

- 顶栏第二行（自动 / 角色 / 虚拟屏）完整可见，pill 不再遮挡；
- 输入框单行结构、无描边、高度 52–56dp，点任意位置都能聚焦输入；
- 消息操作默认不显示，长按才出现；
- 助手与用户消息字号一致，元信息格式统一；
- 消息流里没有「连接中」这类状态行，状态只在顶栏或底栏出现一次；
- 深色主题下气泡文字仍可读。

## P5 包名彻底更换（com.eta.agy → com.agyapp.client）

已定：`applicationId`、`namespace`、代码目录、`package` 行全部换成 `com.agyapp.client`，不留 eta 痕迹。

步骤：

1. `app/build.gradle.kts`：第 7 行 `namespace = "com.agyapp.client"`、第 11 行 `applicationId = "com.agyapp.client"`。
2. 目录移动：`git mv app/src/main/kotlin/com/eta/agy app/src/main/kotlin/com/agyapp/client`
   （移动后 `com/eta` 空目录要删掉，不要留空壳）。
3. 30 个 `.kt` 文件首行 `package com.agyapp.client` → `package com.agyapp.client`；
   同包内没有跨包 import，不需要改 import。
4. `PhoneCtlInstaller.kt:53-54`：
   `SELF_PKG="com.agyapp.client"`、`SELF_ACT="com.agyapp.client/.MainActivity"`。
5. `AndroidManifest.xml` 与 `res/xml/*` 不用改：组件名都是相对名（`.AgyAccessibilityService`），
   FileProvider authority 用的是 `${applicationId}.fileprovider`，会随 applicationId 自动变。
6. 全工程自查：`rg -n "com\.eta" --glob '!build/**'` 结果应为 0（`docs/`、`AGENTS.md` 里的文字引用可以一起更新）。
7. 数据说明（写进提交信息，不必做自动迁移）：换包名 = 全新应用，
   `sessions.json`、`cron_tasks.json`、`bridge.env`、`memories.json`、`personas.json`、SharedPreferences
   都不会继承；无障碍 / 悬浮窗 / 电池白名单 / 通知权限要重新授权。
   旧包 `com.agyapp.client` 与新包可共存，卸载旧包前先把会话导出（设置 → 备份与更新 → 导出会话）。

验收：

- `sh build.sh assembleDebug` 通过，`aapt2 dump badging` 显示 `package: name='com.agyapp.client'`；
- 装机后 `dumpsys accessibility` 里服务名为 `com.agyapp.client/com.agyapp.client.AgyAccessibilityService`；
- bridge 正常起（`filesDir/bridge.env` 有端口与 token）；
- `rg -n "com\.eta"`（排除 build）结果为 0。

## P6 应用图标与名称接入

图标资源已由构建方生成并放进 `app/src/main/res/`：

```
mipmap-anydpi-v26/ic_launcher.xml        adaptive icon（background + foreground + monochrome）
mipmap-anydpi-v26/ic_launcher_round.xml  同上
mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher.png          圆角方 legacy
mipmap-{...}/ic_launcher_round.png                               圆形 legacy
mipmap-{...}/ic_launcher_background.png  (108dp 渐变底 #0A59F7→#4B8DFF)
mipmap-{...}/ic_launcher_foreground.png  (108dp 白色几何 A，66dp 安全区内)
mipmap-{...}/ic_launcher_monochrome.png  (主题化单色)
```

需要改的只有两处：

1. `AndroidManifest.xml` 的 `<application>` 加三行：
   ```xml
   android:icon="@mipmap/ic_launcher"
   android:roundIcon="@mipmap/ic_launcher_round"
   android:label="@string/app_name"
   ```
2. `res/values/strings.xml` 加：`<string name="app_name">agy</string>`
   （桌面显示名，小写保持与界面对齐；若要 "Agy" 自行调整，只改这一处）。

不要改：图标 PNG/XML 本身是已定稿的视觉，如果觉得配色或字形要调，先说，不要自行重画。

验收：桌面图标为蓝底白 A（不是默认机器人），圆形遮罩下完整；长按显示应用名 `agy`；
Android 12+ 开主题图标后显示为单色 A 而不是白方块。

## P14 顶栏额度按钮 + 最近使用快捷行

### P14-1 快捷指令行改为「最近使用」

- 删除「压缩上下文」入口（设置里已有 `/compact`，重复）；
- 不再显示写死的功能建议（总结当前屏幕 / 查今日耗电等）；
- 改为从当前会话历史取最近 3 条用户消息，截前 20 字（去换行与多余空格），按时间倒序做成胶囊；
- 点击只把文本填进输入框，不自动发送；
- 历史为空时不显示这一行；
- 胶囊沿用现有样式：ItemSummary 13sp、cs.card 底、CouiShape(14, 3f)、无描边。

### P14-2 顶栏第二行右侧加额度小按钮

- 位置：顶栏第二行（自动 / 角色 / 虚拟屏 那一行）最右侧；
- 内容：`G 69% · C 78%`，数据来自现有 `s.quota` 解析；字号 ItemSummary 12sp、onSurfaceVariant；
- 样式：cs.card 底、圆角 12、padding 6/3，点击区高度 ≥ 32dp；
- 数据为空时显示 `额度 --`；
- 点击弹 COUI BottomSheet：标题「账号额度」（SheetTitle 18sp），两行进度条（高 6dp、圆角 3dp）+ 百分比，
  底部「刷新」调现有 usage 查询；
- 不要挤进 30sp 大标题那一行，也不要挤掉右上齿轮与三点。

### P14-3 第二行防挤压

顶栏第二行改为 `FlowRow`（`horizontalArrangement = Arrangement.spacedBy(8.dp)`、
`verticalArrangement = Arrangement.spacedBy(6.dp)`），保证「自动 / 角色 / 虚拟屏 / 额度」四个胶囊
在窄屏下自动换行，不被压缩或竖排；每个胶囊内 `Text` 加 `maxLines = 1`、`softWrap = false`。

验收：393dp 宽设备上四个胶囊最多两行、每个都完整可读；额度点击能弹出带进度条的面板并刷新。

## P15 权限与系统状态显示不刷新（悬浮窗 / 相机 / 本地网络 / 电池优化）

现象：系统侧已经授权，App 仍显示「未开启」或「去设置」。

已实测：
- 悬浮窗 `appops get com.agyapp.client SYSTEM_ALERT_WINDOW` → **allow**（2 分钟前授权），设置页仍显示「未开启（点此授权）」；
- 电池优化 `dumpsys deviceidle whitelist` → **user,com.agyapp.client,10526**，设置页仍显示「去设置」。

根因：
1. `SettingsScreen.kt:916/917/1509` 直接在 Composable 里调用 `Settings.canDrawOverlays(ctx)`，没有放进 state、没有在 `ON_RESUME` 重读，授权后返回不重组；
2. `SettingsScreen.kt:932` 的电池优化那行 **`value = "去设置"` 是写死的**，全工程没有 `isIgnoringBatteryOptimizations` 判断，所以永远显示「去设置」；
3. 相机、`ACCESS_LOCAL_NETWORK` 同样没有状态刷新。

做法：

1. 新建 `PermissionState.kt`，提供三个统一的 Composable（都用 `LocalLifecycleOwner` + `ON_RESUME` 重读）：
   ```kotlin
   @Composable fun rememberOverlayGranted(): State<Boolean>
   @Composable fun rememberBatteryWhitelisted(): State<Boolean>   // PowerManager.isIgnoringBatteryOptimizations(packageName)
   @Composable fun rememberPermissionGranted(perm: String): State<Boolean>  // checkSelfPermission
   ```
2. 替换所有直接调用：
   - 悬浮窗：`SettingsScreen.kt:916/917/1509`、`OnboardingScreen.kt:87/96/172/517`；
   - 电池优化：`SettingsScreen.kt:932` 那行改为：
     - 已加入 → `value = "已加入白名单"`、`valueColor = cs.onSurfaceVariant`、点击打开系统电池优化列表（`ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS`）；
     - 未加入 → `value = "去设置"`、`valueColor = cs.accent`、点击发 `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`；
   - 相机、本地网络：用 `rememberPermissionGranted` 显示已授权/未授权。
3. 权限行点击后返回 App 时，靠 `ON_RESUME` 自动刷新，不要要求用户手动点刷新或重启。
4. 健康体检卡（`PermissionHealthCard`）里的 checks 也改用这些 state，okCount 才会跟着变。

验收：
1. 系统里打开悬浮窗 → 返回 App → 设置页立刻「已开启」，健康体检 okCount +1；
2. 已加入电池优化白名单时显示「已加入白名单」，不再是「去设置」；
3. 移除白名单再返回，立刻变回「去设置」；
4. 相机、本地网络授权后同样即时更新；
5. 整个过程不需要重启 App。

## P7 运行时下载与登录账号

### P7-1 下载健壮性
- 改 `HttpURLConnection`，支持 `Range` 断点续传（`.part` 文件），完成后改名；
- 每 256 KB 或 500 ms 更新进度，暴露 progress 状态，别只写 initLog 文本；
- 走 `s.proxyUrl`（`Proxy(Type.HTTP, InetSocketAddress(host, port))`），Java 侧现在完全绕开代理；
- tar 不要硬编码 ksu busybox：`/system/bin/tar` → toybox tar → ksu/magisk busybox → apatch 依次探测；
- 解包后校验文件存在、大小 > 100 MB、sha512 与清单一致；失败回滚旧二进制（`.bak`）；
- 失败提示分阶段：清单 / 下载 / 校验 / 解包 / 安装。

### P7-2 登录与账号
- `importFoldAgyAuth()` 的 shell 有 `|| true` 吞错，即使拷贝失败也 echo OK → 改为分步判断，失败返回 `FAIL:cp` / `FAIL:json`；
- 导入后做 JSON 校验，非法直接提示；
- 明确提示「仅用于一次性迁移，之后不要与 FoldAgy 共用 token」（refresh token 旋转会互相踢下线）；
- 登录成功后跑一次 `agy models`（20 s 超时）验证，失败清 token 提示重试；
- 多账号切换时先备份当前 `.gemini`，再软链目标账号，保证各自独立 refresh；
- 读 token 前做 JSON 解析，失败尝试去掉尾部多余 `}`（最多 3 个），仍失败改名 `.corrupt-时间戳` 并提示重新登录。

## P8 文案统一

术语表（全局替换）：

| 位置 | 统一为 |
|---|---|
| 模型显示 | `Gemini 4 Neon` + 档位中文（低/中/高/极高） |
| 设置里的值 | `Gemini 4 Neon · 高`，不要显示 `neon-high` |
| 连接状态 | `已连接` / `未连接` |
| 量词 | 会话/记忆「条」，技能「项」，MCP/定时任务「个」 |

其他：
- 「自动批准工具」标题是肯定句、副标题是否定行为 → 改「工具自动批准 / 开：不再逐次询问；关：每次调用前弹窗确认」；
- 去掉 `VirtualDisplay`、`Bridge 127.0.0.1:42543`、`flow 脚本` 等实现名，端口移入诊断页；
- 「未配置」重复两次 → `MCP 服务 0 个`、`定时任务 0 个`；
- Skills 行去掉 `Skill · ` 前缀，默认状态不显示「已启用」，只在禁用时标「已禁用」；
- 输入框占位用中文省略号 `…`；补语音按钮 contentDescription。

## P9 CLI 子命令补齐

- `plugin`：列表 + 安装 / 卸载 / 启用 / 禁用（`plugin install|uninstall|enable|disable <name>`），失败显示原始错误；
- `agents`：列出子代理（名字 + 描述），可设为当前会话；
- `changelog`：BottomSheet 展示，等宽、可滚动、可复制，最多 500 行；
- `conversations`：`conversations list/clean`，替代现有自写清理；
- `install`：设置里「初始化 CLI 环境」，执行 `agy install` 并展示输出；
- `--mode`（auto / accept-edits / plan）加设置项，切换后写 settings.json 并提示「新会话生效」；
- `--project` / `--remote-agent` 放「高级 CLI 参数」，先跑 `--help` 确认参数形态再实现；
- `mic-serve` / `remote-control` 低优先，不做就不要留占位文字。

## P10 CLI 进程治理

实测曾残留 14 个 antigravity + 11 个孤儿壳（约 1.06 GB RSS + 800 MB Swap）。

- 启动时登记 PID：`sh -c 'echo $$ > <filesDir>/cli.pid; exec …/antigravity acp'`；
- `Application.onCreate` 与 `Activity.onResume` 调 `killStaleCli()`：读 pid 文件 kill -9，兜底 `pgrep -f` 清理非当前实例；
- 重连 ACP 前：关流 → destroy → kill -9 → 清 pid，再启新进程；
- `runCli` 短命令：waitFor(20s) 后 finally `destroyForcibly()`；
- 覆盖安装自愈：记录安装路径 + versionCode，变化时清一次残留；
- App 退出 / 前台服务停止时 kill 并删 pid。

## P11 极其省电

- **空闲 60 秒杀 CLI**：lastActiveAt + 30 秒一次的 `postDelayed` 检查，无会话/无审批且超时 → kill，下次 `warmupAcp()` 冷启动；
- **WakeLock 精确化**：只在真正执行时 `acquire(PARTIAL_WAKE_LOCK, 5 分钟)`，任务结束立即 release；长时间任务改为每帧输出 renew 60 秒；
- **胶囊动画静态化**：去掉 `repeatCount = INFINITE`，改静态点或 2 秒一次 alpha，息屏停；
- **虚拟屏不用就关**：只有开关打开或任务需要时 start；卡片收起 30 秒无请求 → stop，并 `setOnImageAvailableListener(null)` 后 close；
- **bridge 按需**：仅前台 / 任务中 / 虚拟屏开启时 bindServer，其余 close；
- **OCR 限流**：仅 a11y 与 VH 都为空时触发，同包名最小间隔 5 秒，识别完 close 识别器；
- **省电模式联动**：`isPowerSaveMode()` 时停动画、禁预览、OCR 间隔 15 秒、CLI 空闲退出缩到 20 秒；
- 所有请求/流 finally close，禁止 while(true) 轮询。

验收：待机 1 小时 batterystats 里 CPU < 2 秒；无任务 60 秒后 `pidof antigravity` 为空；任务结束 5 秒内通知/服务/WakeLock 全部消失。

## P12 抽屉优化

- 遮罩 `Color.Black.copy(alpha = 0.32f)`，面板 `CouiShape(24, 3f)`，右侧留 8dp；
- 会话标题 20sp → 16sp（ItemTitle），副标题 15sp → 13sp（ItemSummary），0 条消息不显示；
- 默认标题改 `今天 HH:mm 的对话`，首条消息后自动替换（用户手动改过的不动）；
- 分隔线 0.33dp、`outlineVariant` alpha 0.5；
- 「新对话」按钮高 44dp、圆角 24、文字 16sp、左右 16dp；
- 「显示已归档（1）」改为列表底部次级行 `已归档 1 ›`；
- 会话项 ⋮ 点击区 48dp，选中项 ⋮ 与标题同色；
- 账号区头像 40dp、名字 16sp；点账号行开账号列表，点齿轮进设置。

## P13 收尾

- **人格污染**：`/data/local/tmp/eta/agyapp/AGENTS.md` 是 FoldAgy 人设，已被替换为工程说明（原文件备份为 `AGENTS.foldagy.md.bak`）；如仍自称 FoldAgy，检查 `GEMINI.md` 与 `SYSTEM_APPEND`；
- 消息被底栏遮挡：`contentPadding` 底部 = bottomBar 实测高度 + 16dp（用 `onSizeChanged` 记录，不写死）；
- 圆环数值：`${pct}%`，pct < 3 时不显示；字号 ≥ 12sp，轨道 alpha 0.35；
- 大标题统一：`Theme.kt` 定义 `ScreenTitleStyle`（30sp / SemiBold / letterSpacing -0.2sp）+ `ScreenTitle()` 组件，聊天页 / 设置页 / Skills / 终端 / 浏览器统一引用，禁止散写字号。

## P16 附件：图片与文件

现状：`file` 选项复用图片选择器，选什么都当图片；原图不压缩直接拷，`.jpg` 后缀写死。

- 选择器拆开：相册 `PickVisualMedia`、文件 `OpenDocument("*/*")`、拍照 `TakePicture`；
- 按 mime 分流：`image/*` → 图片；其余 → 文件（记录名称/大小/mime/路径）；
- 图片压缩：`inSampleSize` 采样到长边 ≤ 2048，JPEG 85%，超 1.5 MB 再降到 70，扩展名按真实 mime；
- 文件：复制到 `cacheDir/attachments/`；文本类（text/*、json、md、txt、kt、py、sh、log）内联前 20 KB；
  二进制只写路径 `[附件] 名称（路径：…），需要时用 read_file 读取`；
- 单次最多 8 个，单文件 > 20 MB 提示过大；
- 附件区：图片 60dp 缩略图 + ×；文件一行卡片（类型图标 + 名称 + 大小）+ ×；
- 只发附件不发文字时，气泡显示「（图片）」/「（文件）」；
- 可选：MainActivity 支持 `ACTION_SEND`（image/*、text/*）接收分享。

## P17 审批卡片（需要批准）

现状：卡片半透明叠在消息上，文字互相穿透，完全不可读。

- 改用 COUI `BottomSheet`：标题「需要批准」（SheetTitle 18sp）、副标题工具名（13sp）、
  内容为命令区、底部「拒绝 / 允许」两个动作；背景必须实色，禁止 alpha < 1；
- 命令区：等宽 13sp、`cs.surfaceContainer` 底、`CouiShape(12, 3f)`、内边距 12dp、
  最大高 320dp 内部滚动、横向可滚不换行、右上「复制」图标；
- 按钮：高 40dp、圆角 20、间距 8dp，拒绝在左（次级）、允许在右（Primary）；
  点击后进 loading 态并禁用，防重复提交；
- 若坚持内嵌卡片：背景 `cs.card` alpha=1、24dp 圆角、1dp 描边 0.5 alpha、上下留 12dp。

## P18 消息长按与选择

- 正文用 `SelectionContainer` 包裹：长按可拖选任意片段并复制；
- 气泡外层保留 `combinedClickable`：`onClick` 切换操作条（现在是空实现），`onLongClick` 同样切换，不要吞掉选择手势；
- 用户消息操作条：复制 / 编辑 / 删除；助手消息：复制 / 重新生成 / 删除；
- 删除：二次确认后调 `AgySession.deleteTurn(index)` 并持久化；删除后索引失效，不要缓存旧 index；
- 编辑：用户消息打开现有 EditDialog；若是最后一条用户消息则重发，否则只更新文本并提示「已更新，未重发」；
- 操作条样式：图标 16dp + 文字 13sp、cs.card 底、圆角 16、无描边、间距 8dp，删除项 `cs.error`；
- 出现/消失 120ms fade + 8dp 上移。

## 自测清单

1. cron：`*/2` 任务锁屏 2 分钟自动跑；重启后重排；不双触发。
2. skills：禁用后 `ls $HOME/.gemini/antigravity-cli/builtin/skills` 确认目录已移走；启用后移回。
3. OCR：进微信/游戏 `phone-ctl screen` 返回 `ENGINE=ocr` 且节点非空。
4. 虚拟屏：`phone-ctl vdisplay start` 预览有画面 → 点按准 → `stop` 释放。
5. COUI：截图核对——顶栏 18sp、无字符图标、无 1dp 描边胶囊、圆角只有 24/16/12、设置页无换行标题、运行中底栏高度等于空闲时。
6. 构建：MLKit 已缓存可直接 `assembleDebug`；首次报依赖缺失就联网跑（不要 `--offline`）。

## 不许动

- ACP 协议调用、bridge 端点路径与鉴权头、`phone-ctl` 20 个子命令语义。
- 顶栏/底栏已定稿结构：标题=会话标题、无额度与工作区名、圆环 26dp 带百分比、压缩有确认、底栏 hairline。
- `SecurityGuard` 金融拦截匹配逻辑。
