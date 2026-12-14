package com.agyapp.client.scheduled

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.itos.coui.layout.Group
import com.agyapp.client.SettingItem
import com.agyapp.client.SettingsLazyList
import com.agyapp.client.scheduler.AppStrings
import com.agyapp.client.scheduler.R
import com.agyapp.client.scheduler.ScheduledTaskAlarmScheduler
import com.agyapp.client.scheduler.ScheduledTask
import com.agyapp.client.scheduler.ScheduledTaskDeliveryMode
import com.agyapp.client.scheduler.ScheduledTaskPresets
import com.agyapp.client.scheduler.ScheduledTaskSchedule
import com.agyapp.client.scheduler.ScheduledTaskScheduleCalculator
import com.agyapp.client.scheduler.ScheduledTaskStore
import com.agyapp.client.scheduler.ScheduledTaskTriggerKind
import com.itos.coui.switch.Switch
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonDefaults
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.segmentbutton.SegmentedControl
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import java.util.UUID

/**
 * 定时任务列表页。
 *
 * 结构与 Eta 的 ScheduledTasksScreen 一致：任务卡片列表 + 新建入口 + 快速开始模板；
 * 组件换成 agyapp 的 COUI 体系（Group / SettingItem / Switch / Button）。
 */
@Composable
fun ScheduledTasksScreen(pad: PaddingValues = PaddingValues()) {
    val ctx = LocalContext.current
    var tasks by remember { mutableStateOf(ScheduledTaskStore.load(ctx)) }
    var editing by remember { mutableStateOf<ScheduledTask?>(null) }
    val cs = CouiTheme.colorScheme

    fun reload() {
        tasks = ScheduledTaskStore.load(ctx)
    }

    val currentDraft = editing
    if (currentDraft != null) {
        androidx.activity.compose.BackHandler { editing = null }
        ScheduledTaskEditor(
            draft = currentDraft,
            pad = pad,
            onCancel = { editing = null },
            onSave = { saved ->
                ScheduledTaskStore.upsert(ctx, saved)
                ScheduledTaskAlarmScheduler.rescheduleAll(ctx)
                editing = null
                reload()
            },
        )
        return
    }

    SettingsLazyList(pad) {
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    text = "到点自动让 agent 执行一段指令，结果按通知方式推送。",
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurfaceVariant,
                )
            }
        }

        if (tasks.isEmpty()) {
            item {
                Group(title = "还没有定时任务") {
                    SettingItem(
                        title = "点下方「新建定时任务」，或直接选一个快速开始模板",
                        value = "",
                        valueColor = cs.onSurfaceVariant,
                    )
                }
            }
        } else {
            item {
                Group(title = "全部任务（${tasks.size}）") {
                    tasks.forEachIndexed { index, task ->
                        if (index > 0) com.itos.coui.layout.Divider()
                        TaskRow(
                            task = task,
                            onEdit = { editing = task },
                            onToggle = { enabled ->
                                val next = task.copy(enabled = enabled, nextRunAt = if (enabled) {
                                    ScheduledTaskScheduleCalculator.computeNextRunAt(
                                        schedule = task.schedule,
                                        afterMs = System.currentTimeMillis(),
                                        quietHours = task.quietHours,
                                    )
                                } else null)
                                ScheduledTaskStore.upsert(ctx, next)
                                ScheduledTaskAlarmScheduler.rescheduleAll(ctx)
                                reload()
                            },
                        )
                    }
                }
            }
        }

        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Button(
                    text = "新建定时任务",
                    onClick = {
                        editing = ScheduledTask(
                            id = UUID.randomUUID().toString(),
                            name = "",
                            prompt = "",
                        )
                    },
                    colors = CouiButtonDefaults.primaryColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        item {
            Group(
                title = "快速开始",
                footer = "选一个模板会预填名称、指令与运行时间，保存前还能改。",
            ) {
                ScheduledTaskPresets.all.forEachIndexed { index, preset ->
                    if (index > 0) com.itos.coui.layout.Divider()
                    SettingItem(
                        title = AppStrings.get(preset.titleRes, ""),
                        summary = AppStrings.get(preset.subtitleRes, ""),
                        value = "",
                        valueColor = cs.onSurfaceVariant,
                        showArrow = true,
                        onClick = {
                            editing = ScheduledTask(
                                id = UUID.randomUUID().toString(),
                                name = AppStrings.get(preset.defaultNameRes, ""),
                                prompt = AppStrings.get(preset.promptRes, ""),
                                schedule = preset.schedule,
                                deliveryMode = preset.deliveryMode,
                                sessionMode = preset.sessionMode,
                                capabilities = preset.capabilities,
                            )
                        },
                    )
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun TaskRow(
    task: ScheduledTask,
    onEdit: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val scheduleText = remember(task.schedule, task.nextRunAt) {
        runCatching {
            ScheduledTaskScheduleCalculator.describeSchedule(task.schedule)
        }.getOrDefault("")
    }
    SettingItem(
        title = task.name.ifBlank { "未命名任务" },
        summary = buildString {
            append(scheduleText)
            task.nextRunAt?.let { next ->
                val label = runCatching {
                    ScheduledTaskScheduleCalculator.formatNextRunLabel(next, System.currentTimeMillis())
                }.getOrNull()
                if (!label.isNullOrBlank()) append(" · ").append(label)
            }
        }.ifBlank { null },
        value = "",
        valueColor = cs.onSurfaceVariant,
        showArrow = true,
        onClick = onEdit,
    )
}

/**
 * 定时任务全屏编辑页（替代原 Dialog 弹窗，点进列表/模板直接全屏编辑）。
 */
@Composable
fun ScheduledTaskEditor(
    draft: ScheduledTask,
    pad: PaddingValues = PaddingValues(),
    onCancel: () -> Unit,
    onSave: (ScheduledTask) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    var name by remember { mutableStateOf(draft.name) }
    var prompt by remember { mutableStateOf(draft.prompt) }
    var kind by remember { mutableStateOf(draft.schedule.kind) }
    var hour by remember { mutableStateOf(draft.schedule.hour) }
    var minute by remember { mutableStateOf(draft.schedule.minute) }
    var cron by remember { mutableStateOf(draft.schedule.cronExpression) }
    var intervalMinutes by remember { mutableStateOf(draft.schedule.intervalMinutes) }
    var delivery by remember { mutableStateOf(draft.deliveryMode) }
    var browser by remember { mutableStateOf(draft.capabilities.browserTools) }
    var deviceRead by remember { mutableStateOf(draft.capabilities.deviceReadTools) }
    var terminal by remember { mutableStateOf(draft.capabilities.terminalTools) }

    val schedule = ScheduledTaskSchedule(
        kind = kind,
        hour = hour,
        minute = minute,
        cronExpression = cron,
        intervalMinutes = intervalMinutes,
        triggerAtEpochMs = draft.schedule.triggerAtEpochMs,
        daysOfWeek = draft.schedule.daysOfWeek,
        timezoneId = draft.schedule.timezoneId,
    )
    val validationError = remember(schedule) {
        runCatching { ScheduledTaskScheduleCalculator.validateSchedule(schedule, System.currentTimeMillis()) }
            .getOrNull()
    }
    val nextRun: Long? = remember(schedule, validationError) {
        if (validationError != null) null
        else runCatching {
            ScheduledTaskScheduleCalculator.computeNextRunAt(schedule, System.currentTimeMillis())
        }.getOrNull()
    }

    SettingsLazyList(pad) {
        item {
            Group(title = "任务内容") {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    FieldLabel("任务名称", cs)
                    com.itos.coui.textfield.TextField(
                        value = name,
                        onValueChange = { name = it },
                        placeholder = "例如 每日晚间简报",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))

                    FieldLabel("要 agent 做什么", cs)
                    com.itos.coui.textfield.TextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        placeholder = "用一句话描述，越具体越好",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        item {
            val scheduleFooter = when {
                validationError != null -> validationError
                nextRun != null -> {
                    val label = runCatching {
                        ScheduledTaskScheduleCalculator.formatNextRunLabel(nextRun, System.currentTimeMillis())
                    }.getOrNull().orEmpty()
                    if (label.isNotEmpty()) "下次运行：$label" else null
                }
                else -> null
            }
            Group(title = "运行时间", footer = scheduleFooter) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val row1Kinds = listOf(
                        ScheduledTaskTriggerKind.DAILY to "每天",
                        ScheduledTaskTriggerKind.WEEKDAYS to "工作日",
                        ScheduledTaskTriggerKind.WEEKLY to "每周",
                    )
                    val row2Kinds = listOf(
                        ScheduledTaskTriggerKind.INTERVAL to "间隔",
                        ScheduledTaskTriggerKind.ONCE to "一次性",
                        ScheduledTaskTriggerKind.CRON to "Cron",
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        row1Kinds.forEach { (k, label) ->
                            Button(
                                text = label,
                                style = if (kind == k) com.itos.coui.button.CouiButtonStyle.Primary else com.itos.coui.button.CouiButtonStyle.Secondary,
                                onClick = { kind = k },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        row2Kinds.forEach { (k, label) ->
                            Button(
                                text = label,
                                style = if (kind == k) com.itos.coui.button.CouiButtonStyle.Primary else com.itos.coui.button.CouiButtonStyle.Secondary,
                                onClick = { kind = k },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    when (kind) {
                        ScheduledTaskTriggerKind.DAILY,
                        ScheduledTaskTriggerKind.WEEKDAYS,
                        ScheduledTaskTriggerKind.WEEKLY -> {
                            Text(
                                text = "触发时间：${"%02d".format(hour)}:${"%02d".format(minute)}",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    text = "−1 小时",
                                    onClick = {
                                        val total = (hour * 60 + minute - 60 + 1440) % 1440
                                        hour = total / 60
                                        minute = total % 60
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                Button(
                                    text = "+1 小时",
                                    onClick = {
                                        val total = (hour * 60 + minute + 60) % 1440
                                        hour = total / 60
                                        minute = total % 60
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                Button(
                                    text = "+15 分钟",
                                    onClick = {
                                        val total = (hour * 60 + minute + 15) % 1440
                                        hour = total / 60
                                        minute = total % 60
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        ScheduledTaskTriggerKind.INTERVAL -> {
                            Text(
                                text = "每隔 ${ScheduledTaskScheduleCalculator.formatInterval(intervalMinutes)}",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf(30, 60, 180).forEach { m ->
                                    Button(
                                        text = "${m}分",
                                        onClick = { intervalMinutes = m },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                        ScheduledTaskTriggerKind.CRON -> {
                            com.itos.coui.textfield.TextField(
                                value = cron,
                                onValueChange = { cron = it },
                                placeholder = "0 9 * * 1-5",
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        ScheduledTaskTriggerKind.ONCE -> {
                            Text(
                                text = "一次性任务：保存后按「一次性」规则在下一次整点触发",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        item {
            Group(title = "通知方式") {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    SegmentedControl(
                        labels = listOf("每次都通知", "有变化才通知", "静默"),
                        selectedIndex = delivery.ordinal.coerceIn(0, 2),
                        onSelected = { idx ->
                            delivery = ScheduledTaskDeliveryMode.entries.getOrNull(idx) ?: ScheduledTaskDeliveryMode.ALWAYS
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        item {
            Group(title = "能力边界") {
                com.itos.coui.layout.Item(
                    title = { Text(text = "网页搜索", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    trailing = { Switch(checked = browser, onCheckedChange = { browser = it }) },
                    onClick = { browser = !browser },
                )
                com.itos.coui.layout.Divider()
                com.itos.coui.layout.Item(
                    title = { Text(text = "读取设备信息", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    trailing = { Switch(checked = deviceRead, onCheckedChange = { deviceRead = it }) },
                    onClick = { deviceRead = !deviceRead },
                )
                com.itos.coui.layout.Divider()
                com.itos.coui.layout.Item(
                    title = { Text(text = "终端与文件", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    trailing = { Switch(checked = terminal, onCheckedChange = { terminal = it }) },
                    onClick = { terminal = !terminal },
                )
            }
        }
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    text = "取消",
                    onClick = onCancel,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    text = "保存",
                    style = com.itos.coui.button.CouiButtonStyle.Primary,
                    enabled = validationError == null,
                    onClick = {
                        if (validationError == null) {
                            onSave(
                                draft.copy(
                                    name = name.trim().ifBlank { "未命名任务" },
                                    prompt = prompt,
                                    schedule = schedule,
                                    deliveryMode = delivery,
                                    capabilities = draft.capabilities.copy(
                                        browserTools = browser,
                                        deviceReadTools = deviceRead,
                                        terminalTools = terminal,
                                    ),
                                    nextRunAt = nextRun,
                                ),
                            )
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun FieldLabel(text: String, cs: com.itos.coui.theme.CouiColorScheme) {
    Text(
        text = text,
        kind = CouiTextKind.ItemSummary,
        color = cs.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 4.dp),
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val cs = CouiTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, kind = CouiTextKind.ItemTitle, color = cs.onSurface, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
