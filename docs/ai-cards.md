# agyapp 生成式 UI 卡片协议（```ui 围栏）

客户端把回复正文里的 ```ui 围栏解析为原生 Compose 卡片（不是 WebView，不执行任何 HTML/JS），流式渲染、断网可用。

## 一、围栏格式

- 围栏语言必须写 `ui`，围栏内**只放 JSON**：单个对象，或对象数组。
- 数组里每个对象是一张卡；卡片按顺序纵向渲染，客户端按宽度与类型自动排版。
- 手机（<600dp）单列；≥600dp 双列；≥840dp 三列。`statistic / feature / action / summary / profile` 属紧凑类型，宽屏下连续出现时并排；其它类型独占整行。
- 卡片 `metadata.layout = "horizontal"` 且多张卡时，改为横向滚动（每张 300dp 宽）。

```ui
[
  {"type": "hero", "title": "一句话结论", "description": "补充说明"},
  {"type": "chart", "title": "访问量", "data": {"chartType": "line", "labels": ["1日", "2日"], "series": [{"name": "PV", "values": [120, 180]}]}}
]
```

## 二、卡片字段

| 字段 | 类型 | 说明 |
|---|---|---|
| `type` | string | 卡片类型，见第三节；未知类型降级为纯文本卡片 |
| `id` | string | 可选，稳定标识；用于收藏记忆（缺失时按原始内容哈希） |
| `title` | string | 卡片标题 |
| `description` | string | 卡片说明 / 摘要 |
| `data` | object | 类型专属数据，见第三节 |
| `metadata` | object | 元信息：`updatedAt`、`layout`（`horizontal`）、`kind`（如 `official` / `fact` / `ai`）等 |
| `sources` | array | 来源列表：`[{"title": "...", "domain": "...", "url": "..."}]` |
| `status` | string | `success`（默认） / `loading` / `error` / `empty` |
| `actions` | array | 操作标签列表，如 `["立即查看", "复制"]` |

## 三、30 种 type 与 data 结构

| type | 用途 | data 关键字段 |
|---|---|---|
| `hero` | 结论大字卡 | 无（用 title / description） |
| `statistic` | 指标卡 | `value`、`unit`、`tag`、`tone`、`note` |
| `comparison` | 对比卡 | `items: [{name, summary, tag, tone}]` |
| `timeline` | 时间线 | `events: [{time, title, description}]` |
| `prediction` | 预测 | `items: [{label, value, unit, delta, trend, tone, note}]`、`updatedAt` |
| `chart` | 图表 | `chartType`: `bar`/`line`/`area`/`pie`/`scatter`、`labels: []`、`series: [{name, values: []}]`、`unit` |
| `research` | 研究综述 | `points: []`、`conclusion` |
| `progress` | 进度 | `label`、`note`、`steps: [{name, status}]` |
| `warning` | 风险提示 | `level`、`reasons: []`、`suggestions: []`、`impact` |
| `expandable` | 折叠详情 | `sections` / `points` |
| `sources` | 来源 | `items: [{title, domain, url}]` |
| `recommendation` | 推荐 | `items: [{name, tag, tone, summary}]` |
| `action` | 操作建议 | `items: [{label, description}]` |
| `profile` | 资料卡 | `fields` / `items` |
| `ranking` | 排行 | `items: [{rank, name, score, unit, delta, trend, note}]` |
| `feature` | 功能/能力 | `items: [{name, summary}]` |
| `code` | 代码 | `code`、`language` |
| `file` | 文件 | `name`、`path`、`size`、`type` |
| `media` | 媒体 | `url`、`type`、`caption` |
| `summary` | 总结 | `points: []` |
| `bento` | 组合模块 | `items: [{type, title, data}]` |
| `dashboard` | 仪表盘 | `metrics: [{label, value, unit}]` |
| `evidence` | 证据 | `points: []`、`sources` |
| `proscons` | 优缺点 | `pros: []`、`cons: []` |
| `decision` | 决策 | `options: [{name, label, description}]`、`conclusion` |
| `workflow` | 流程 | `steps: [{name, description, status}]` |
| `calendar` | 日程 | `events: [{date, time, title, location}]` |
| `table` | 表格 | `columns: []`、`rows: [[...]]` |
| `map` | 地点 | `name`、`address`、`lat`、`lng`、`note` |
| `form` | 表单 | `fields: [{name, label, type, placeholder, options}]`、`submitLabel` |

### 示例：comparison

```ui
{
  "type": "comparison",
  "title": "方案对比",
  "data": {
    "items": [
      {"name": "方案 A", "summary": "延迟 20ms，成本低", "tag": "推荐", "tone": "green"},
      {"name": "方案 B", "summary": "吞吐更高，部署复杂", "tag": "备选", "tone": "blue"}
    ]
  }
}
```

### 示例：chart

```ui
{
  "type": "chart",
  "title": "近 3 日访问量",
  "data": {
    "chartType": "bar",
    "labels": ["周一", "周二", "周三"],
    "series": [{"name": "访问量", "values": [120, 180, 150]}],
    "unit": "次"
  }
}
```

## 四、状态

- `success`：正常渲染（缺省值）。
- `loading`：显示骨架卡片，流式阶段未闭合围栏即走此状态。
- `error`：错误卡片 + 复制原文；围栏内 JSON 非法时触发。
- `empty`：空态卡片，提示无内容。

## 五、安全约束

- 白名单渲染：仅识别已知字段与 30 种 type，所有文本按纯文本显示，不解析 HTML。
- 不执行 HTML / JS / eval，不加载远程脚本；图片仅按 URL 加载。
- 未知 type 降级为纯文本卡片，不崩溃。
- 不伪造来源与链接：所有数字、价格、来源需来自真实数据或联网结果，缺失应明说；预测类必须标明「官方 / 事实 / AI 推测」。

## 六、流式行为

- 围栏未闭合：显示骨架卡片，内容随流式增量更新。
- 流结束后围栏仍未闭合：显示错误卡。
- JSON 解析失败：显示错误卡，并保留「复制原文」入口。

## 七、交互能力

- 展开 / 收起：长内容卡片（如代码、折叠详情）可展开收起。
- 复制：复制卡片文本（`aiCardToText`）。
- 分享：优先分享卡片 PNG——用 `graphicsLayer.record` 录制卡片（先铺卡片色合成到页面底色的不透明底，再叠内容），BMP 落 `cacheDir/card_share/card_<time>.png`，经 `FileProvider`（authority `<packageName>.fileprovider`）分享；录制失败时回落到系统分享卡片文本。
- 收藏：长按/收藏按钮，按 `id`（或内容哈希）持久化到本地。
- 来源跳转：点击来源打开链接（UriHandler），走安全 UriHandler 包装。
- 表单提交：`form` 卡片可填写并提交，带防重复提交；提交态持久化在 SharedPreferences `agy` 的 `ai_form_submit:<id>`（`id` 缺失时用 `h` + 原始内容哈希）里，重启后已提交的表单仍保持已提交态。

## 八、render_cards 工具（MCP）

- 工具名 `render_cards`，参数 `json`：与 ```ui 围栏同格式的 JSON 字符串（单个对象或对象数组）。
- 客户端仍在本地 MCP（`http://127.0.0.1:<port>/mcp`，server name `agyapp-cards`）暴露该工具，模型调用后由本地校验 `parseAiCards`：
  - 校验通过：卡片追加到当前回复末尾，返回「已渲染 N 张卡片」提示，模型不要在正文重复输出 JSON/HTML；
  - 校验失败：返回 `isError: true` 的错误文本，让模型修正参数后重试。
- 目前仅 agy 后端在 `session/new` 时挂上本机 MCP；其它后端仍走 ```ui 手写围栏。
- 相关提示词说明见 AGENTS.md 文档 v9。

## 九、HTML 卡片（```webview 围栏）

与 ```ui 原生卡片互补：` ```ui ` 表达不了的自绘图表 / 可视化，用 ` ```webview ` 围栏包一段 HTML，在对话里直接用 WebView 渲染（可交互图表）。

### 围栏写法

- 语言标记：`webview`（别名 `htmlview`，不区分大小写）。
- 语法：` ```webview `、` ```webview 320 `、` ```webview 320 标题 `、` ```webview 标题 `（也接受 `height=320`）。
- 数字是卡片高度 dp，允许 120–900，缺省 320；宽度自动适配屏幕，不是宽度。
- 标题取值顺序：围栏标题 > HTML `<title>` > 兜底「可视化图表」。
- 模型若把 `<!doctype html>` / `<html>` 裸写在正文里（漏了围栏），`wrapLooseHtml` 会自动包成 ` ```webview 320 ` 围栏，避免满屏源码。

### 内嵌 WebView 安全设置

- JS 开启（图表库需要），`domStorageEnabled = false`；禁用文件访问（`allowFileAccess = false`）、禁用内容访问（`allowContentAccess = false`）。
- 禁止页面内跳转：`shouldOverrideUrlLoading` 恒返回 true，外链与自跳一律吞掉。
- 不注入任何 JavascriptInterface；`setSupportZoom(false)`、禁用缩放控件；`mediaPlaybackRequiresUserGesture = true`。
- `shouldInterceptRequest` 只接管虚拟域名 `https://agyapp.local/`。

### 主题适配

- 基础适配：`adaptHtmlForTheme` 浅色只保证透明底；深色把硬编码白底改成 transparent、深色文字改 `#E6E6E6`，并在 `<head>` 注入基础样式；缺 viewport 时 `ensureViewport` 补 `width=device-width, initial-scale=1.0`。
- 打开页面后按当前主题注入矫正脚本：深色 `DARK_LIFT_JS`（暗色文字按色相提亮到 L≥72%，亮色背景换同色相 26% 亮度半透明）、浅色 `LIGHT_DIM_JS`（过浅文字压到 L=38%）。
- `noChromeCss`：去掉点击高亮、focus outline、文本选中高亮等蓝牙框（输入框保留可选中文字）。

### COUI 强制覆盖样式（couiCss）

- 单主色：浅色 `#0080FF` / 深色 `#1A8CFF`，链接和强调字统一主色。
- 外卡（`.card/.box/.tile/...`）：24px 圆角、无描边（去掉 box-shadow），浅色下白底；按钮/chip 类 999px 圆角、无描边、字重 500。
- chip 中性底（浅 `rgba(0,0,0,.06)` / 深 `rgba(255,255,255,.08)`）灰字，选中态（`.active` / `aria-selected` / ...）主色浅底 + 主色字。
- 辅助文字（`small/.sub/.muted/.meta/.desc/.note`）统一灰色；body 左右留白 16px。

### CDN 本地化（离线可用）

- ECharts / Chart.js 的 CDN 地址由 `rewriteCdnToLocal` 改写成 `https://agyapp.local/echarts.min.js`、`https://agyapp.local/chart.umd.min.js`。
- 请求由 `serveLocalAsset` 从 APK assets 读本地文件返回：`assets/echarts.min.js`、`assets/chart.umd.min.js`，断网也能画图。

### 自动测高

- 页面加载完成后在 120ms / 500ms / 1200ms 三次探测：先注入主题矫正脚本，再执行 `MEASURE_HEIGHT_JS` 量实测高度。
- CSS px = dp（viewport 为 `width=device-width`），不除 density。
- 卡片高度 = 实测高度钳制在 `[声明高度, 1600]` dp 区间；超过 1600dp 标记溢出，卡片底部显示「内容没显示全 · 点这里放大查看」，点击进入放大页。
- 放大页（`WebViewZoomScreen`）：COUI `Scaffold` + `TopAppBar(useCouiBlur = true)` 真模糊顶栏；正文是高度=实测内容高度的不可滚 WebView，装进 COUI `LazyColumn` 滚动（支持 fling / 指数衰减惯性），纵向手势在 WebView 与列表之间逐段移交；右上角「⋯」支持字号 －/＋（70–160）与复制原文。

### 卡片头操作

- 与原生卡片共用 `MdCardHeaderActions`：收藏、放大（进入放大页）、刷新（重载 HTML）、复制（围栏原文）；「⋯」更多菜单收纳放大/刷新/复制与分享等操作。

### 交互细节

- 卡片内纵向拖动：WebView 能滚就滚 WebView；到顶/底后剩余位移与惯性交给聊天列表（`pointerInteropFilter` 手势移交）。
- 卡片头隐藏动作按钮后录帧（见第七节分享 PNG），避免把按钮截进分享图。
