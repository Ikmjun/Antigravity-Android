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
}
