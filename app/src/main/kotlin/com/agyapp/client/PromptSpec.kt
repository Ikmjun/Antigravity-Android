package com.agyapp.client

/**
 * 提示词策略的单一来源：可视化格式偏好与卡片规则只在这里写一次，
 * SYSTEM_APPEND / AGENTS_MD / 每轮 hint 都从这里插值，避免三处措辞互相打架。
 */
internal object PromptPolicy {
    /** 时间线/历程/流程的首选形态：彩色 HTML 时间线（用户偏好的视觉风格）。 */
    const val TIMELINE_PREFERENCE =
        "时间线 / 历程 / 流程图优先用 ```webview HTML 画成彩色时间线（横轴或竖轴 + 圆点节点 + 彩色标签/分区，围栏可带标题，如 ```webview 380 标题），透明背景、字号不小于 12px；排版简单时才用 ```ui timeline / workflow。"

    /** 这些结构化内容用 ```ui 原生卡片，不要用 HTML 画。 */
    const val UI_CARD_RULES =
        "表格用 ```ui table（columns/rows），对比用 comparison，指标用 statistic/dashboard，排行用 ranking，预测用 prediction——这些不要用 HTML 画。"

    /** COUI 视觉规范：模型写 ```webview HTML 时的颜色/形状硬约束（单主色、白卡无描边 24dp 圆角、黑灰字）。 */
    const val COUI_HTML_RULES = """HTML 卡片必须按 COUI 视觉写（否则客户端会强制覆盖）：只用 1 个主色 #0080FF（深色 #1A8CFF），颜色只表语义（警示红 #EB3B2F、橙 #FF7700、绿 #00BD13 仅用于风险/成功）；卡片 background:#fff（深色用透明+浅描边）;border-radius:24px;border:none，不加彩色描边、不加彩色左竖条（要竖条只用主色 3px）；标题 color:rgba(0,0,0,.9) 16px/500，说明 color:rgba(0,0,0,.55) 13px;年份/辅助文字用灰色;只有可点击动作和选中态用主色;chip 未选中 background:rgba(0,0,0,.06);border:none;color:rgba(0,0,0,.75)，选中 background:rgba(0,128,255,.14);color:#0080FF；圆角统一（外卡 24px、小块 12px、chip 999px）；页面左右留 16px;不要把整页涂成彩色。"""

    private val TIME_WORDS = listOf("时间线", "时间轴", "历程", "发展史", "时间表", "沿革", "演变", "流程", "步骤", "大事记")
    private val CARD_WORDS = listOf("表格", "对比", "比较", "排行", "排名", "指标", "统计", "预测", "ui", "卡片")
    private val CHART_WORDS = listOf("图表", "柱状", "折线", "饼图", "条形", "雷达", "热力", "曲线", "可视化", "chart", "graph", "plot", "diagram", "svg", "画个", "画一个", "画张", "图示", "趋势图")

    /**
     * 每轮注入的场景化提示：基础一句（很短）+ 命中场景才附加对应段落。
     * 以前每轮都塞整段近两千字，纯闲聊也带；现在只有提到图形/卡片/时间线等才展开。
     */
    fun hintFor(prompt: String): String {
        val low = prompt.lowercase()
        val time = TIME_WORDS.any { low.contains(it) }
        val card = CARD_WORDS.any { low.contains(it) }
        val chart = CHART_WORDS.any { low.contains(it) }
        val sb = StringBuilder()
        sb.append("[可视化] 需要直观展示时直接在回复正文用围栏输出（不写文件、不给链接、不调工具）：图表用 ```webview 高度 [标题] 围栏包 HTML（透明背景）；结构化内容用 ```ui 围栏输出 JSON（type/title/data，有 render_cards 工具时优先调工具）；结论卡 ```callout、对比 ```compare、来源 ```sources。")
        sb.append("\n- 多步骤任务（3 步及以上）请调用 update_plan 维护任务清单（plan 数组，每项含 step 与 status：pending/in_progress/completed），开始、推进、完成时更新，界面会显示任务清单卡片；步骤标题一律使用简短简体中文（与用户语言一致）。")
        if (time) sb.append("\n- ").append(TIMELINE_PREFERENCE)
        if (card) sb.append("\n- ").append(UI_CARD_RULES)
        if (chart) {
            sb.append("\n- 图表 HTML 骨架：```webview 320\n<!doctype html><html><head><meta charset=\"utf-8\"></head><body style=\"margin:0;background:transparent;font-family:sans-serif;font-size:13px\">在此写完整 HTML（内联 SVG 或纯 JS 手绘可不依赖网络；ECharts / Chart.js 的 CDN 地址已本地缓存可直接引用）</body></html>\n```")
        }
        if (chart || time) sb.append("\n- ").append(COUI_HTML_RULES)
        if (time || card || chart) {
            sb.append("\n- 写 HTML 必须整段放在 ```webview 围栏里，绝不裸写 <!doctype html>；简单问答不要用卡片。")
        }
        return sb.toString()
    }
}
