package com.agyapp.client
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import android.view.Surface
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import com.itos.coui.sheet.BottomSheet
import com.itos.coui.sheet.CouiSheetButton
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme


internal data class ModelTierOption(val id: String, val tierLabel: String, val order: Int)
internal data class ModelFamilyGroup(val title: String, val sortKey: Int, val options: List<ModelTierOption>)

internal fun groupModelsForSheet(models: List<String>): List<ModelFamilyGroup> {
    val tierNames = mapOf(
        "low" to ("Low" to 1),
        "medium" to ("Medium" to 2),
        "high" to ("High" to 3),
        "xhigh" to ("XHigh" to 4),
    )
    val grouped = linkedMapOf<String, MutableList<ModelTierOption>>()
    for (id in models) {
        val low = id.lowercase()
        val parts = id.split("-")
        val last = parts.lastOrNull()?.lowercase()
        val tierInfo = tierNames[last]
        val familyTitle = if (parts.size >= 2 && tierInfo != null) {
            parts.dropLast(1).joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
        } else {
            id.split("-").joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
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

@Composable
internal fun ModelPickerSheet(
    visible: androidx.compose.runtime.MutableState<Boolean>,
    models: List<String>,
    selectedModel: String,
    onSelect: (String) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val groups = remember(models) { groupModelsForSheet(models) }
    val selectedFamily = remember(groups, selectedModel) {
        groups.firstOrNull { g -> g.options.any { it.id == selectedModel } }?.title
    }
    var expandedFamily by remember(selectedFamily, visible.value) { mutableStateOf(selectedFamily) }

    BottomSheet(
        visible = visible,
        sheetHeight = (LocalConfiguration.current.screenHeightDp * 0.62f).dp,
        showDragHandle = true,
        material = null,
        leadingButton = CouiSheetButton(
            label = "关闭",
            onClick = { visible.value = false },
        ),
        titleContent = {
            Text(
                text = "选择模型与思考档位",
                kind = CouiTextKind.SheetTitle,
            )
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 6.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
                groups.forEach { group ->
                    val isSelectedGroup = group.options.any { it.id == selectedModel }
                    val isExpanded = expandedFamily == group.title && group.options.size > 1
                    val cardBg = if (isSelectedGroup) cs.accent.copy(alpha = 0.10f) else cs.onSurface.copy(alpha = 0.045f)
                    val cardShape = CouiShape(16.dp, 3f)

                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(cardShape)
                            .background(cardBg)
                            .then(
                                if (isSelectedGroup) Modifier.border(1.4.dp, cs.accent, cardShape)
                                else Modifier,
                            )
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
                            Text(
                                text = group.title,
                                kind = CouiTextKind.ItemTitle,
                                color = if (isSelectedGroup) cs.accent else cs.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            val capTag = remember(group.title) { modelCapabilityTag(group.title) }
                            if (capTag != null) {
                                Text(
                                    text = capTag,
                                    kind = CouiTextKind.GroupFooter,
                                    color = if (isSelectedGroup) cs.accent else cs.onSurfaceVariant,
                                    modifier = Modifier
                                        .clip(CouiShape(8.dp, 3f))
                                        .background(
                                            if (isSelectedGroup) cs.accent.copy(alpha = 0.14f)
                                            else cs.card,
                                        )
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                            }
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
            }
        }
    }

internal fun modelCapabilityTag(title: String): String? {
    val low = title.lowercase()
    return when {
        "neon" in low -> "均衡推理"
        "carbon" in low -> "极速响应"
        "hydrogen" in low -> "深度思考"
        "pro" in low || "orchestrator" in low -> "多模态编排"
        "flash" in low -> "轻量极速"
        else -> null
    }
}

internal fun splitModelFamilyAndTier(id: String): Pair<String, String> {
    val tierMap = mapOf(
        "low" to "Low",
        "medium" to "Medium",
        "high" to "High",
        "xhigh" to "XHigh",
    )
    val parts = id.split("-").filter { it.isNotBlank() }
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


