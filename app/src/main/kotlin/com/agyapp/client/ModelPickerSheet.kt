package com.agyapp.client
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import android.os.Build
import android.view.Surface
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.verticalScroll
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.layout.Divider
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.button.Button
import com.itos.coui.chip.ChipTabRow
import com.itos.coui.chip.CouiChipTabItem
import com.itos.coui.sheet.BottomSheet
import com.itos.coui.sheet.CouiSheetButton
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme


internal data class ModelTierOption(val id: String, val tierLabel: String, val order: Int)
internal data class ModelFamilyGroup(val title: String, val sortKey: Int, val options: List<ModelTierOption>)

/** 尾部的 `[low]` / `[high]`（Codex 的 modelId 形如 gpt-6.3-astra[high]）。 */
private val MODEL_BRACKET_TIER = Regex("""^(.*?)\[([A-Za-z0-9_-]+)]$""")

private val MODEL_TIER_LABELS = mapOf(
    "minimal" to ("Minimal" to 0),
    "low" to ("Low" to 1),
    "medium" to ("Medium" to 2),
    "high" to ("High" to 3),
    "xhigh" to ("XHigh" to 4),
    "max" to ("Max" to 5),
    "ultra" to ("Ultra" to 6),
    "persistent" to ("Persistent" to 7),
)

internal fun groupModelsForSheet(models: List<String>): List<ModelFamilyGroup> {
    val tierNames = MODEL_TIER_LABELS
    val grouped = linkedMapOf<String, MutableList<ModelTierOption>>()
    for (id in models) {
        if (id.contains("orchestrator", ignoreCase = true)) continue
        // 两种写法：agy 的 gemini-4-neon-high（-tier 结尾）；codex 的 gpt-6.3-astra[high]（[tier] 结尾）
        val bracket = MODEL_BRACKET_TIER.find(id)?.groupValues
        val base = bracket?.get(1) ?: id
        val parts = base.replace('/', '-').split("-").filter { it.isNotBlank() }
        val last = (bracket?.get(2) ?: parts.lastOrNull())?.lowercase()
        val fromBracket = bracket != null
        val tierInfo = tierNames[last]
        val familyTitle = if (!fromBracket && parts.size >= 2 && tierInfo != null) {
            joinModelFamilyParts(parts.dropLast(1))
        } else {
            joinModelFamilyParts(parts)
        }
        val opt = ModelTierOption(
            id = id,
            tierLabel = tierInfo?.first ?: "默认",
            order = tierInfo?.second ?: 0,
        )
        grouped.getOrPut(familyTitle) { mutableListOf() }.add(opt)
    }
    return grouped.entries.map { (title, opts) ->
        ModelFamilyGroup(
            title = title,
            sortKey = modelSortKey(opts.first().id),
            options = opts.sortedBy { it.order },
        )
    }.sortedBy { it.sortKey }
}

private val ORCH_PLANNERS = listOf(
    "Neon" to "gemini-4-neon",
    "Carbon" to "gemini-4-carbon",
    "Opus 5.5" to "claude-opus-5-5",
)
private val ORCH_EXECUTORS = listOf(
    "Hydrogen" to "gemini-4-hydrogen",
    "Sonnet 5.5" to "claude-sonnet-5-5",
)
private val ORCH_TIERS = listOf(
    "Low" to "low",
    "Medium" to "medium",
    "High" to "high",
    "XHigh" to "xhigh",
)

@Composable
internal fun ModelPickerSheet(
    visible: androidx.compose.runtime.MutableState<Boolean>,
    models: List<String>,
    selectedModel: String,
    provider: ProviderDef? = null,
    orchestratorPlanner: String = "",
    orchestratorExecutor: String = "",
    /** 是否是 agy 后端：只有 agy 才有「自动（Antigravity 推荐）」入口和 Orchestrator 双模型编排。 */
    agyExtras: Boolean = true,
    onRefresh: () -> Unit = {},
    onApplyOrchestrator: (plannerId: String, executorId: String) -> Unit = { _, _ -> },
    onSelect: (String) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val groups = remember(models) { groupModelsForSheet(models) }
    val isOrchSelected = selectedModel.contains("orchestrator", ignoreCase = true)
    val selectedFamily = remember(groups, selectedModel, isOrchSelected) {
        if (isOrchSelected) "Orchestrator"
        else groups.firstOrNull { g -> g.options.any { it.id == selectedModel } }?.title
    }
    var expandedFamily by remember(selectedFamily, visible.value) { mutableStateOf(selectedFamily) }

    // 解析当前 Orchestrator 配置
    var plannerModelIdx by remember(orchestratorPlanner, visible.value) {
        val idx = ORCH_PLANNERS.indexOfFirst { (_, prefix) -> orchestratorPlanner.startsWith(prefix) }
        mutableStateOf(if (idx >= 0) idx else 0)
    }
    var plannerTierIdx by remember(orchestratorPlanner, visible.value) {
        val idx = ORCH_TIERS.indexOfFirst { (_, suffix) -> orchestratorPlanner.endsWith("-$suffix") }
        mutableStateOf(if (idx >= 0) idx else 2) // 默认 High
    }
    var executorModelIdx by remember(orchestratorExecutor, visible.value) {
        val idx = ORCH_EXECUTORS.indexOfFirst { (_, prefix) -> orchestratorExecutor.startsWith(prefix) }
        mutableStateOf(if (idx >= 0) idx else 0)
    }
    var executorTierIdx by remember(orchestratorExecutor, visible.value) {
        val idx = ORCH_TIERS.indexOfFirst { (_, suffix) -> orchestratorExecutor.endsWith("-$suffix") }
        mutableStateOf(if (idx >= 0) idx else 2) // 默认 High
    }

    BottomSheet(
        visible = visible,
        sheetHeight = (LocalConfiguration.current.screenHeightDp * 0.72f).dp,
        showDragHandle = true,
        material = null,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 顶部标题栏：左对齐标题 + 右侧刷新按钮
            Row(
                Modifier.fillMaxWidth().padding(bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (provider != null) provider.name else "选择模型与思考档位",
                        kind = CouiTextKind.SheetTitle,
                        color = cs.onSurface,
                    )
                    if (provider != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            ProviderMiniIcon(provider, size = 13.dp)
                            Text(
                                text = "${provider.protocol.label} · ${models.size} 个模型",
                                kind = CouiTextKind.GroupFooter,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                }
                Text(
                    text = "↻",
                    kind = CouiTextKind.SheetTitle,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier
                        .clip(CouiShape(12.dp, 3f))
                        .clickable { onRefresh() }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
            // 1. 自动默认（Antigravity 推荐）——只有 agy 后端有
            val autoSelected = selectedModel.isBlank()
            val cardShape = CouiShape(16.dp, 3f)
            if (agyExtras) Row(
                Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(if (autoSelected) cs.accent.copy(alpha = 0.10f) else cs.onSurface.copy(alpha = 0.045f))
                    .then(if (autoSelected) Modifier.border(1.4.dp, cs.accent, cardShape) else Modifier)
                    .clickable { onSelect("") }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ModelBrandIcon(modelId = "", size = 20.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "自动（Antigravity 推荐）",
                    kind = CouiTextKind.ItemTitle,
                    color = if (autoSelected) cs.accent else cs.onSurface,
                )
            }

            // 2. 普通模型家族列表
            groups.forEach { group ->
                val isSelectedGroup = group.options.any { it.id == selectedModel }
                val isExpanded = expandedFamily == group.title && group.options.size > 1
                val cardBg = if (isSelectedGroup) cs.accent.copy(alpha = 0.10f) else cs.onSurface.copy(alpha = 0.045f)

                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(cardBg)
                        .then(if (isSelectedGroup) Modifier.border(1.4.dp, cs.accent, cardShape) else Modifier)
                        .clickable {
                            if (group.options.size <= 1) {
                                onSelect(group.options.first().id)
                            } else {
                                expandedFamily = if (expandedFamily == group.title) null else group.title
                            }
                        }
                        .animateContentSize(CouiMotion.ContentSizeSpring)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ModelBrandIcon(
                            modelId = group.options.first().id,
                            size = 20.dp,
                            fallbackProvider = provider,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = group.title,
                            kind = CouiTextKind.ItemTitle,
                            color = if (isSelectedGroup) cs.accent else cs.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        if (group.options.size > 1) {
                            Text(
                                text = "${group.options.size} 档 " + if (isExpanded) "⌃" else "⌄",
                                kind = CouiTextKind.GroupFooter,
                                color = if (isSelectedGroup) cs.accent else cs.onSurfaceVariant,
                            )
                        }
                    }
                    if (isExpanded) {
                        Spacer(Modifier.height(12.dp))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            group.options.forEach { opt ->
                                val active = opt.id == selectedModel
                                val pillShape = CouiShape(12.dp, 3f)
                                Text(
                                    text = opt.tierLabel,
                                    kind = CouiTextKind.ItemSummary,
                                    color = if (active) Color.White else cs.onSurface,
                                    modifier = Modifier
                                        .pressBounce { onSelect(opt.id) }
                                        .clip(pillShape)
                                        .background(if (active) cs.accent else cs.card)
                                        .then(
                                            if (!active) Modifier.border(0.7.dp, cs.outlineVariant.copy(alpha = 0.35f), pillShape)
                                            else Modifier,
                                        )
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                }
            }

            // 3. Orchestrator（规划 + 执行）专属配置卡片——只有 agy 后端的双模型编排才有
            if (agyExtras) {
                val isOrchExpanded = expandedFamily == "Orchestrator"
                val orchBg = if (isOrchSelected || isOrchExpanded) cs.accent.copy(alpha = 0.08f) else cs.onSurface.copy(alpha = 0.045f)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(orchBg)
                        .then(if (isOrchSelected) Modifier.border(1.4.dp, cs.accent, cardShape) else Modifier)
                        .clickable {
                            expandedFamily = if (expandedFamily == "Orchestrator") null else "Orchestrator"
                        }
                        .animateContentSize(CouiMotion.ContentSizeSpring)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ModelBrandIcon(modelId = "orchestrator", size = 20.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Orchestrator",
                            kind = CouiTextKind.ItemTitle,
                            color = if (isOrchSelected) cs.accent else cs.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "规划+执行 " + if (isOrchExpanded) "⌃" else "⌄",
                            kind = CouiTextKind.GroupFooter,
                            color = if (isOrchSelected) cs.accent else cs.onSurfaceVariant,
                        )
                    }
                    if (isOrchExpanded) {
                        Spacer(Modifier.height(14.dp))
                        Text(text = "规划模型", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ORCH_PLANNERS.forEachIndexed { idx, (label, prefix) ->
                                val active = plannerModelIdx == idx
                                val pillShape = CouiShape(12.dp, 3f)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(pillShape)
                                        .background(if (active) cs.accent else cs.card)
                                        .then(if (!active) Modifier.border(0.7.dp, cs.outlineVariant.copy(alpha = 0.35f), pillShape) else Modifier)
                                        .clickable { plannerModelIdx = idx }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                ) {
                                    ModelBrandIcon(modelId = prefix, size = 14.dp)
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = label,
                                        kind = CouiTextKind.ItemSummary,
                                        color = if (active) Color.White else cs.onSurface,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        if (Build.VERSION.SDK_INT >= 34) {
                            ChipTabRow(
                                modifier = Modifier.fillMaxWidth(),
                                items = ORCH_TIERS.mapIndexed { idx, (label, _) -> CouiChipTabItem(idx, label) },
                                selectedKey = plannerTierIdx,
                                onSelectedKeyChange = { plannerTierIdx = it as Int },
                                dark = CouiTheme.isDark,
                                selectedColor = cs.accent,
                                selectedContentColor = Color.White,
                            )
                        } else {
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ORCH_TIERS.forEachIndexed { idx, (label, _) ->
                                    val active = plannerTierIdx == idx
                                    val pillShape = CouiShape(10.dp, 3f)
                                    Text(
                                        text = label,
                                        kind = CouiTextKind.GroupFooter,
                                        color = if (active) cs.accent else cs.onSurfaceVariant,
                                        modifier = Modifier
                                            .clip(pillShape)
                                            .background(if (active) cs.accent.copy(alpha = 0.14f) else cs.card)
                                            .border(
                                                width = if (active) 1.2.dp else 0.7.dp,
                                                color = if (active) cs.accent else cs.outlineVariant.copy(alpha = 0.35f),
                                                shape = pillShape,
                                            )
                                            .clickable { plannerTierIdx = idx }
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        Divider()
                        Spacer(Modifier.height(14.dp))

                        Text(text = "执行模型", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ORCH_EXECUTORS.forEachIndexed { idx, (label, prefix) ->
                                val active = executorModelIdx == idx
                                val pillShape = CouiShape(12.dp, 3f)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(pillShape)
                                        .background(if (active) cs.accent else cs.card)
                                        .then(if (!active) Modifier.border(0.7.dp, cs.outlineVariant.copy(alpha = 0.35f), pillShape) else Modifier)
                                        .clickable { executorModelIdx = idx }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                ) {
                                    ModelBrandIcon(modelId = prefix, size = 14.dp)
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = label,
                                        kind = CouiTextKind.ItemSummary,
                                        color = if (active) Color.White else cs.onSurface,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        if (Build.VERSION.SDK_INT >= 34) {
                            ChipTabRow(
                                modifier = Modifier.fillMaxWidth(),
                                items = ORCH_TIERS.mapIndexed { idx, (label, _) -> CouiChipTabItem(idx, label) },
                                selectedKey = executorTierIdx,
                                onSelectedKeyChange = { executorTierIdx = it as Int },
                                dark = CouiTheme.isDark,
                                selectedColor = cs.accent,
                                selectedContentColor = Color.White,
                            )
                        } else {
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ORCH_TIERS.forEachIndexed { idx, (label, _) ->
                                    val active = executorTierIdx == idx
                                    val pillShape = CouiShape(10.dp, 3f)
                                    Text(
                                        text = label,
                                        kind = CouiTextKind.GroupFooter,
                                        color = if (active) cs.accent else cs.onSurfaceVariant,
                                        modifier = Modifier
                                            .clip(pillShape)
                                            .background(if (active) cs.accent.copy(alpha = 0.14f) else cs.card)
                                            .border(
                                                width = if (active) 1.2.dp else 0.7.dp,
                                                color = if (active) cs.accent else cs.outlineVariant.copy(alpha = 0.35f),
                                                shape = pillShape,
                                            )
                                            .clickable { executorTierIdx = idx }
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(16.dp))
                        val pName = ORCH_PLANNERS[plannerModelIdx].first
                        val pTier = ORCH_TIERS[plannerTierIdx].first
                        val eName = ORCH_EXECUTORS[executorModelIdx].first
                        val eTier = ORCH_TIERS[executorTierIdx].first
                        val pId = "${ORCH_PLANNERS[plannerModelIdx].second}-${ORCH_TIERS[plannerTierIdx].second}"
                        val eId = "${ORCH_EXECUTORS[executorModelIdx].second}-${ORCH_TIERS[executorTierIdx].second}"
                        Button(
                            text = "应用 · $pName $pTier + $eName $eTier",
                            style = CouiButtonStyle.Primary,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { onApplyOrchestrator(pId, eId) },
                        )
                    }
                }
            }
            }
        }
    }
}

internal fun modelCapabilityTag(title: String): String? {
    val low = title.lowercase()
    return when {
        "neon" in low -> "均衡推理"
        // 官方定位：Carbon 是最深、最慢的长程推理档，Hydrogen 才是日常快速执行档
        "carbon" in low -> "深度推理"
        "hydrogen" in low -> "快速响应"
        "pro" in low || "orchestrator" in low -> "多模态编排"
        "flash" in low -> "轻量快速"
        else -> null
    }
}

internal fun splitModelFamilyAndTier(id: String): Pair<String, String> {
    val tierMap = mapOf(
        "low" to "Low",
        "medium" to "Medium",
        "high" to "High",
        "xhigh" to "XHigh",
        "max" to "Max",
        "ultra" to "Ultra",
        "persistent" to "Persistent",
    )
    // codex 的 modelId 形如 gpt-6.3-astra[high]：方括号里是档位
    val bracket = MODEL_BRACKET_TIER.find(id)?.groupValues
    if (bracket != null) {
        val base = bracket[1].replace('/', '-').split("-").filter { it.isNotBlank() }
        val tier = tierMap[bracket[2].lowercase()] ?: bracket[2]
        return joinModelFamilyParts(base) to tier
    }
    val parts = id.replace('/', '-').split("-").filter { it.isNotBlank() }
    val last = parts.lastOrNull()?.lowercase()
    return if (parts.size >= 2 && last in tierMap) {
        joinModelFamilyParts(parts.dropLast(1)) to (tierMap[last] ?: "")
    } else {
        joinModelFamilyParts(parts) to ""
    }
}

/**
 * 把模型 id 的家族段拼成可读名称：连续的数字段合并成版本号（`opus-5-5` → `Opus 5.5`），
 * 避免顶栏出现 `Claude Opus 5 5` 这种看起来像重复的写法。
 */
private fun joinModelFamilyParts(parts: List<String>): String {
    val out = StringBuilder()
    var version: String? = null
    fun flushVersion() {
        version?.let {
            if (out.isNotEmpty()) out.append(' ')
            out.append(it)
            version = null
        }
    }
    parts.forEach { raw ->
        val cap = raw.replaceFirstChar { c -> c.uppercase() }
        if (raw.isNotEmpty() && raw.all { it.isDigit() }) {
            version = version?.let { "$it.$cap" } ?: cap
        } else {
            flushVersion()
            if (out.isNotEmpty()) out.append(' ')
            out.append(cap)
        }
    }
    flushVersion()
    return out.toString()
}

internal fun modelSortKey(id: String): Int {
    val low = id.lowercase()
    val family = when {
        "neon" in low -> 0
        "carbon" in low -> 10
        "hydrogen" in low -> 20
        "flash" in low -> 30
        "pro" in low -> 40
        else -> 90
    }
    val tier = when {
        low.endsWith("-low") -> 1
        low.endsWith("-medium") -> 2
        low.endsWith("-high") -> 3
        low.endsWith("-xhigh") -> 4
        else -> 5
    }
    return family + tier
}

internal fun formatModelLabel(id: String, displayNames: Map<String, String> = emptyMap()): String {
    displayNames[id]?.takeIf { it.isNotBlank() }?.let { return it }
    val clean = id.removePrefix("gemini-4-").removePrefix("gemini-")
    val tierMap = mapOf(
        "low" to "低思考",
        "medium" to "中思考",
        "high" to "高思考",
        "xhigh" to "极高思考",
    )
    val parts = clean.split("-")
    val last = parts.lastOrNull()?.lowercase()
    return if (parts.size >= 2 && last in tierMap) {
        val name = joinModelFamilyParts(parts.dropLast(1))
        "$name · ${tierMap[last]}"
    } else {
        joinModelFamilyParts(parts)
    }
}


