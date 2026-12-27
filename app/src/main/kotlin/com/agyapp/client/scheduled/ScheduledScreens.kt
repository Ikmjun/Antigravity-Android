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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.agyapp.client.CouiDestructive
import com.agyapp.client.CronHistoryStore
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
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.segmentbutton.SegmentedControl
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import java.util.UUID
import com.itos.coui.picker.CalendarPicker
import com.itos.coui.picker.CouiPickerDefaults
import com.itos.coui.picker.WheelPicker
import com.itos.coui.picker.couiPickerSelectionLines
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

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
            onDelete = {
                ScheduledTaskStore.delete(ctx, currentDraft.id)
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

        if (android.os.Build.VERSION.SDK_INT >= 31) {
            val am = ctx.getSystemService(android.content.Context.ALARM_SERVICE) as? android.app.AlarmManager
            if (am != null && !am.canScheduleExactAlarms()) {
                item {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Text(
                            text = "系统未授予精确闹钟权限，定时任务可能会延迟几分钟触发。",
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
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
    val subtitle = buildString {
        if (!task.enabled) append("已停用 · ")
        append(scheduleText)
        task.nextRunAt?.let { next ->
            val label = runCatching {
                ScheduledTaskScheduleCalculator.formatNextRunLabel(next, System.currentTimeMillis())
            }.getOrNull()
            if (!label.isNullOrBlank()) append(" · ").append(label)
        }
    }.ifBlank { null }
    com.itos.coui.layout.Item(
        title = {
            Text(
                text = task.name.ifBlank { "未命名任务" },
                kind = CouiTextKind.ItemTitle,
                color = if (task.enabled) cs.onSurface else cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        summary = subtitle?.let { s ->
            {
                Text(
                    text = s,
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurfaceVariant,
                )
            }
        },
        // 行内的开关：点整行进编辑，拨开关只切启用状态
        trailing = {
            Switch(checked = task.enabled, onCheckedChange = onToggle)
        },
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
    onDelete: (() -> Unit)? = null,
) {
    val cs = CouiTheme.colorScheme
    // 以任务 id 为 key：编辑 A 取消后紧接着点 B，状态必须重新取 B 的值
    val key = draft.id
    var name by remember(key) { mutableStateOf(draft.name) }
    var prompt by remember(key) { mutableStateOf(draft.prompt) }
    var enabled by remember(key) { mutableStateOf(draft.enabled) }
    var kind by remember(key) { mutableStateOf(draft.schedule.kind) }
    var hour by remember(key) { mutableStateOf(draft.schedule.hour) }
    var minute by remember(key) { mutableStateOf(draft.schedule.minute) }
    var cron by remember(key) { mutableStateOf(draft.schedule.cronExpression) }
    var intervalMinutes by remember(key) { mutableStateOf(draft.schedule.intervalMinutes) }
    var intervalText by remember(key) { mutableStateOf(draft.schedule.intervalMinutes.toString()) }
    var days by remember(key) { mutableStateOf(draft.schedule.daysOfWeek) }
    var onceAt by remember(key) { mutableStateOf(draft.schedule.triggerAtEpochMs ?: defaultOnceAtMs()) }
    var delivery by remember(key) { mutableStateOf(draft.deliveryMode) }
    var browser by remember(key) { mutableStateOf(draft.capabilities.browserTools) }
    var deviceRead by remember(key) { mutableStateOf(draft.capabilities.deviceReadTools) }
    var deviceAction by remember(key) { mutableStateOf(draft.capabilities.deviceActionTools) }
    var terminal by remember(key) { mutableStateOf(draft.capabilities.terminalTools) }
    var mcp by remember(key) { mutableStateOf(draft.capabilities.mcpTools) }
    var gui by remember(key) { mutableStateOf(draft.capabilities.guiTools) }

    val schedule = ScheduledTaskSchedule(
        kind = kind,
        hour = hour,
        minute = minute,
        cronExpression = cron,
        intervalMinutes = intervalMinutes,
        triggerAtEpochMs = if (kind == ScheduledTaskTriggerKind.ONCE) onceAt else draft.schedule.triggerAtEpochMs,
        daysOfWeek = days,
        timezoneId = draft.schedule.timezoneId,
    )
    val validationError = remember(schedule, draft.quietHours) {
        runCatching {
            ScheduledTaskScheduleCalculator.validateSchedule(
                schedule,
                System.currentTimeMillis(),
                quietHours = draft.quietHours,
            )
        }.getOrNull()
    }
    val nextRun: Long? = remember(schedule, validationError) {
        if (validationError != null) null
        else runCatching {
            ScheduledTaskScheduleCalculator.computeNextRunAt(
                schedule = schedule,
                afterMs = System.currentTimeMillis(),
                quietHours = draft.quietHours,
            )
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
                            if (kind == ScheduledTaskTriggerKind.WEEKLY) {
                                Text(
                                    text = "重复星期（可多选）",
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                                // 7 颗星期按钮分两行（4 + 3），单行在 360dp 宽屏上会被挤扁
                                listOf(listOf(1, 2, 3, 4), listOf(5, 6, 7)).forEach { rowDays ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        rowDays.forEach { d ->
                                            Button(
                                                text = "周${weekdayLabel(d)}",
                                                style = if (d in days) CouiButtonStyle.Primary else CouiButtonStyle.Secondary,
                                                onClick = {
                                                    days = if (d in days) days - d else days + d
                                                },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                text = "触发时间：${"%02d".format(hour)}:${"%02d".format(minute)}",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .couiPickerSelectionLines(cs.outlineVariant)
                                    .padding(vertical = CouiPickerDefaults.padding),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                WheelPicker(
                                    modifier = Modifier.width(CouiPickerDefaults.columnWidth),
                                    value = hour,
                                    onValueChange = { hour = it },
                                    valueRange = 0..23,
                                    label = "小时",
                                    formatter = { "%02d".format(it) },
                                )
                                WheelPicker(
                                    modifier = Modifier.width(CouiPickerDefaults.columnWidth),
                                    value = minute,
                                    onValueChange = { minute = it },
                                    valueRange = 0..59,
                                    label = "分钟",
                                    repeatIntervalMillis = 100,
                                    formatter = { "%02d".format(it) },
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
                                        onClick = {
                                            intervalMinutes = m
                                            intervalText = m.toString()
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            com.itos.coui.textfield.TextField(
                                value = intervalText,
                                onValueChange = { raw ->
                                    val filtered = raw.filter { it.isDigit() }.take(6)
                                    intervalText = filtered
                                    if (filtered.isEmpty()) {
                                        intervalMinutes = 0
                                    } else {
                                        filtered.toIntOrNull()?.let { intervalMinutes = it }
                                    }
                                },
                                placeholder = "自定义间隔分钟数（至少 5）",
                                modifier = Modifier.fillMaxWidth(),
                            )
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
                            val zone = remember { ZoneId.systemDefault() }
                            val onceDateTime = remember(onceAt, zone) { Instant.ofEpochMilli(onceAt).atZone(zone) }
                            val onceDate = onceDateTime.toLocalDate()
                            var showCalendar by remember(key) { mutableStateOf(false) }
                            Text(
                                text = "触发日期：${onceDate.monthValue}月${onceDate.dayOfMonth}日（周${weekdayLabel(onceDate.dayOfWeek.value)}）",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                            Button(
                                text = if (showCalendar) "收起日历" else "选择日期",
                                onClick = { showCalendar = !showCalendar },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (showCalendar) {
                                CalendarPicker(
                                    modifier = Modifier.fillMaxWidth(),
                                    value = onceDate,
                                    onValueChange = { picked: LocalDate ->
                                        onceAt = picked
                                            .atTime(onceDateTime.toLocalTime())
                                            .atZone(zone)
                                            .toInstant()
                                            .toEpochMilli()
                                        showCalendar = false
                                    },
                                )
                            }
                            Text(
                                text = "触发时间：${"%02d".format(onceDateTime.hour)}:${"%02d".format(onceDateTime.minute)}",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .couiPickerSelectionLines(cs.outlineVariant)
                                    .padding(vertical = CouiPickerDefaults.padding),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                WheelPicker(
                                    modifier = Modifier.width(CouiPickerDefaults.columnWidth),
                                    value = onceDateTime.hour,
                                    onValueChange = { h -> onceAt = setOnceHourMinute(onceAt, h, onceDateTime.minute) },
                                    valueRange = 0..23,
                                    label = "小时",
                                    formatter = { "%02d".format(it) },
                                )
                                WheelPicker(
                                    modifier = Modifier.width(CouiPickerDefaults.columnWidth),
                                    value = onceDateTime.minute,
                                    onValueChange = { m -> onceAt = setOnceHourMinute(onceAt, onceDateTime.hour, m) },
                                    valueRange = 0..59,
                                    label = "分钟",
                                    repeatIntervalMillis = 100,
                                    formatter = { "%02d".format(it) },
                                )
                            }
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
            Group(
                title = "能力边界",
                footer = "只能在全局开关基础上收窄；关掉的能力在审批层直接拒绝，不会弹窗打扰",
            ) {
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
                    title = { Text(text = "设备动作（修改设置/发短信等）", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    trailing = { Switch(checked = deviceAction, onCheckedChange = { deviceAction = it }) },
                    onClick = { deviceAction = !deviceAction },
                )
                com.itos.coui.layout.Divider()
                com.itos.coui.layout.Item(
                    title = { Text(text = "终端与文件", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    trailing = { Switch(checked = terminal, onCheckedChange = { terminal = it }) },
                    onClick = { terminal = !terminal },
                )
                com.itos.coui.layout.Divider()
                com.itos.coui.layout.Item(
                    title = { Text(text = "MCP 插件", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    trailing = { Switch(checked = mcp, onCheckedChange = { mcp = it }) },
                    onClick = { mcp = !mcp },
                )
                com.itos.coui.layout.Divider()
                com.itos.coui.layout.Item(
                    title = { Text(text = "控屏操作（phone-ctl）", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    summary = {
                        Text(
                            text = "默认关闭：熄屏/锁屏时后台安全运行",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    },
                    trailing = { Switch(checked = gui, onCheckedChange = { gui = it }) },
                    onClick = { gui = !gui },
                )
            }
        }
        item {
            Group(title = "任务状态") {
                SwitchRow(
                    label = "启用（到点自动运行）",
                    checked = enabled,
                    onChange = { enabled = it },
                )
            }
        }
        if (draft.createdAt > 0L) {
            item {
                val ctx = LocalContext.current
                val history = remember(key) {
                    CronHistoryStore.forTask(ctx, draft.id).take(5)
                }
                val fmt = remember { java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()) }
                Group(title = "运行历史（最近 ${history.size} 条）") {
                    if (history.isEmpty()) {
                        com.itos.coui.layout.Item(
                            title = {
                                Text(
                                    text = "暂无运行记录",
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                            },
                        )
                    } else {
                        history.forEachIndexed { idx, e ->
                            if (idx > 0) com.itos.coui.layout.Divider()
                            com.itos.coui.layout.Item(
                                title = {
                                    Text(
                                        text = "${fmt.format(java.util.Date(e.timestamp))}  ${if (e.success) "✓ 成功" else "✗ 失败"}",
                                        kind = CouiTextKind.ItemTitle,
                                        color = if (e.success) cs.onSurface else CouiDestructive,
                                    )
                                },
                                summary = {
                                    Text(
                                        text = e.summary.ifBlank { "（无输出）" },
                                        kind = CouiTextKind.ItemSummary,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
        if (onDelete != null && draft.createdAt > 0L) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Button(
                        text = "删除任务",
                        onClick = onDelete,
                        colors = CouiButtonDefaults.secondaryColors(CouiTheme.isDark).copy(content = CouiDestructive),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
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
                                    enabled = enabled,
                                    schedule = schedule,
                                    deliveryMode = delivery,
                                    capabilities = draft.capabilities.copy(
                                        browserTools = browser,
                                        deviceReadTools = deviceRead,
                                        deviceActionTools = deviceAction,
                                        terminalTools = terminal,
                                        mcpTools = mcp,
                                        guiTools = gui,
                                    ),
                                    nextRunAt = if (enabled) nextRun else null,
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
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, kind = CouiTextKind.ItemTitle, color = cs.onSurface, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

// ── 一次性任务的时间工具 ────────────────────────────────────────────────

private const val DAY_MS = 24 * 60 * 60 * 1000L
private const val HOUR_MS = 60 * 60 * 1000L

/** 新建一次性任务时的默认触发时刻：下一个整点。 */
private fun defaultOnceAtMs(nowMs: Long = System.currentTimeMillis()): Long {
    val cal = java.util.Calendar.getInstance()
    cal.timeInMillis = nowMs + HOUR_MS
    cal.set(java.util.Calendar.MINUTE, 0)
    cal.set(java.util.Calendar.SECOND, 0)
    cal.set(java.util.Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}

/** 保持日期不变，只替换时分（秒与毫秒归零）。 */
private fun setOnceHourMinute(ms: Long, hour: Int, minute: Int): Long {
    val zone = ZoneId.systemDefault()
    return Instant.ofEpochMilli(ms).atZone(zone)
        .withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        .toInstant().toEpochMilli()
}

private fun formatOnceAt(ms: Long): String {
    val fmt = java.text.SimpleDateFormat("M月d日 E HH:mm", java.util.Locale.CHINA)
    return fmt.format(java.util.Date(ms))
}

/** 1..7 → 一..日（与 ScheduledTaskSchedule.daysOfWeek 的 ISO 编号一致）。 */
private fun weekdayLabel(day: Int): String = when (day) {
    1 -> "一"
    2 -> "二"
    3 -> "三"
    4 -> "四"
    5 -> "五"
    6 -> "六"
    7 -> "日"
    else -> "?"
}
