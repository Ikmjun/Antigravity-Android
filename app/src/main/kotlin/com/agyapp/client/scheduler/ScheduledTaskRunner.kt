package com.agyapp.client.scheduler

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.agyapp.client.AgyApp
import com.agyapp.client.AgySession
import com.agyapp.client.CronHistoryStore
import com.agyapp.client.Role
import com.agyapp.client.RunService
import com.agyapp.client.RunStatus
import com.agyapp.client.Session
import com.agyapp.client.start
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 定时任务的执行体。
 *
 * 与 Eta 的 `ScheduledTaskRunner` 对应，但执行端换成了 agyapp 自己的会话层：
 * 一次触发 = 在 [AgySession] 里挑/建一个后台会话 → 调 CLI 跑 prompt → 轮询到 run 结束 →
 * 回写任务状态并按投递方式发通知。
 *
 * 为什么不复用旧 `CronReceiver`：旧实现用 `session.newSession()` 会直接切走用户当前正在看的
 * 会话；这里走 `AgySession.start(session, …)`（内部已支持非当前会话，回合写在 `session.turns`），
 * 后台跑完用户界面不会被顶掉。
 *
 * 任务级能力裁剪（`capabilities.guiTools` 等）在 ACP 审批层生效：运行前把任务的
 * capabilities 挂到 [AgySession.sessionCapabilities]，`session/request_permission`
 * 会按 [ScheduledTaskCapabilityGate] 拒掉被关掉的类别（后台跑不能弹窗等人）。
 */
internal object ScheduledTaskRunner {

    private const val TAG = "AgyScheduledTask"
    private const val POLL_INTERVAL_MS = 500L
    private const val SUMMARY_MAX_CHARS = 160
    private const val ISOLATED_SESSION_TAG = "scheduled-isolated"
    private const val MAX_ISOLATED_SESSIONS = 50
    private val storeLock = Any()

    private val titleTimeFormat: SimpleDateFormat
        get() = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)

    /** 收到闹钟广播后调用。做完判定就返回，真正的执行放到后台线程。 */
    fun fire(ctx: Context, taskId: String) {
        val now = System.currentTimeMillis()
        val task = ScheduledTaskStore.load(ctx).firstOrNull { it.id == taskId && it.enabled }
        if (task == null) {
            Log.i(TAG, "任务 $taskId 已删除或被停用，跳过")
            ScheduledTaskAlarmScheduler.scheduleNext(ctx)
            return
        }
        val scheduledFor = task.nextRunAt ?: now
        val decision = ScheduledTaskScheduleCalculator.evaluateMisfire(task, scheduledFor, now)

        if (decision is ScheduledTaskScheduleCalculator.MisfireDecision.Wait) {
            // 闹钟提前唤醒：不提前执行，重新挂上下一次闹钟
            ScheduledTaskAlarmScheduler.scheduleNext(ctx)
            return
        }

        if (decision is ScheduledTaskScheduleCalculator.MisfireDecision.Skip) {
            val next = ScheduledTaskScheduleCalculator.computeNextRunAt(
                schedule = task.schedule,
                afterMs = now,
                quietHours = task.quietHours,
                anchorMs = scheduledFor,
            )
            patch(ctx, taskId) {
                it.copy(
                    lastStatus = ScheduledTaskRunStatus.SKIPPED,
                    lastSummary = decision.reason,
                    lastRunAt = now,
                    nextRunAt = next,
                    enabled = it.enabled && next != null,
                )
            }
            Log.i(TAG, "跳过「${task.name}」：${decision.reason}")
            ScheduledTaskAlarmScheduler.scheduleNext(ctx)
            return
        }

        // 先把 nextRunAt 推到未来再执行：这样执行期间（可能好几分钟）不会有第二个闹钟
        // 触发同一个任务，scheduleNext 也能立刻挑出另一个待跑任务。
        val next = ScheduledTaskScheduleCalculator.computeNextRunAt(
            schedule = task.schedule,
            afterMs = now,
            quietHours = task.quietHours,
            anchorMs = scheduledFor,
        )
        patch(ctx, taskId) {
            it.copy(
                nextRunAt = next,
                lastRunAt = now,
                lastStatus = ScheduledTaskRunStatus.RUNNING,
                // 一次性任务跑完就没有下一次了，顺手关掉开关，界面不会一直挂着「待运行」
                enabled = it.enabled && (next != null || it.schedule.kind != ScheduledTaskTriggerKind.ONCE),
            )
        }
        ScheduledTaskAlarmScheduler.scheduleNext(ctx)

        // 广播里启动前台服务：exact alarm 触发的 receiver 属于 FGS 启动豁免场景，
        // 服务一起来进程就不会被回收，执行可以安心跑在后台线程上。
        val serviceStart = runCatching { RunService.start(ctx) }
        if (serviceStart.isFailure) {
            // 启动前台服务失败：回滚刚写入的 RUNNING/nextRunAt 状态，并按失败收尾
            patch(ctx, taskId) {
                it.copy(
                    nextRunAt = task.nextRunAt,
                    lastRunAt = task.lastRunAt,
                    lastStatus = task.lastStatus,
                    enabled = task.enabled,
                )
            }
            val msg = serviceStart.exceptionOrNull()?.message ?: "启动前台服务失败"
            finish(ctx, taskId, ScheduledTaskRunStatus.FAILED, msg, null)
            ScheduledTaskAlarmScheduler.scheduleNext(ctx)
            return
        }
        Thread({ execute(ctx, task) }, "agy-scheduled-${task.id.take(8)}").start()
    }

    // ── 执行 ──────────────────────────────────────────────────────────────

    private fun execute(ctx: Context, task: ScheduledTask) {
        val session = (ctx.applicationContext as? AgyApp)?.session
        if (session == null) {
            finish(ctx, task.id, ScheduledTaskRunStatus.FAILED, "应用进程未就绪，本次未能执行", null)
            return
        }
        val target = runCatching { onMain { resolveSession(ctx, session, task) } }
            .getOrElse { error ->
                Log.w(TAG, "创建会话失败：${error.message}")
                null
            }
        if (target == null) {
            finish(ctx, task.id, ScheduledTaskRunStatus.FAILED, "无法创建会话，本次未能执行", null)
            return
        }

        // 任务级能力边界：审批层按这个裁剪，任务跑完/中断时清掉
        session.sessionCapabilities[target.id] = task.capabilities
        try {
            val beforeCount = runCatching { session.sessionOf(target.id)?.turns?.size ?: 0 }.getOrDefault(0)
            val started = runCatching { onMain { session.start(target, task.buildPrompt(), emptyList()) } }
            if (started.isFailure) {
                val msg = started.exceptionOrNull()?.message ?: "启动失败"
                finish(ctx, task.id, ScheduledTaskRunStatus.FAILED, msg, target.id)
                return
            }

            val timeoutMs = task.timeoutSeconds
                .coerceIn(ScheduledTask.MIN_TIMEOUT_SECONDS, ScheduledTask.MAX_TIMEOUT_SECONDS) * 1000L
            val deadline = SystemClock.elapsedRealtime() + timeoutMs
            var timedOut = false
            while (true) {
                runCatching { Thread.sleep(POLL_INTERVAL_MS) }
                val active = runCatching { onMain { session.runningSessions.contains(target.id) } }
                    .getOrDefault(false)
                if (!active) break
                if (SystemClock.elapsedRealtime() >= deadline) {
                    timedOut = true
                    break
                }
            }
            if (timedOut) {
                runCatching { onMain { session.cancel(target.id) } }
                runCatching { Thread.sleep(800) }
            }

            // 只认本轮新追加的 turn：否则会话里上一轮的旧结论会被当成本次结果
            val turn = runCatching {
                session.sessionOf(target.id)?.turns
                    ?.takeIf { it.size > beforeCount }
                    ?.drop(beforeCount)
                    ?.lastOrNull { it.role == Role.Agent }
            }.getOrNull()

            val text = turn?.text.orEmpty().trim()
            val status = when {
                timedOut -> ScheduledTaskRunStatus.TIMEOUT
                turn == null -> ScheduledTaskRunStatus.FAILED
                turn.status == RunStatus.FAILED -> ScheduledTaskRunStatus.FAILED
                turn.status == RunStatus.CANCELLED -> ScheduledTaskRunStatus.CANCELLED
                turn.status == RunStatus.RUNNING -> ScheduledTaskRunStatus.TIMEOUT
                else -> ScheduledTaskRunStatus.DELIVERED
            }
            val summary = when (status) {
                ScheduledTaskRunStatus.TIMEOUT -> "运行超过 ${task.timeoutSeconds} 秒，已中断"
                ScheduledTaskRunStatus.FAILED ->
                    turn?.meta?.takeIf { it.isNotBlank() && it != "agy · 完成" } ?: "运行失败"
                ScheduledTaskRunStatus.CANCELLED -> "已取消"
                else -> compact(text)
            }
            finish(ctx, task.id, status, summary, target.id)
        } finally {
            session.sessionCapabilities.remove(target.id)
        }
    }

    // ── 收尾 ──────────────────────────────────────────────────────────────

    private fun finish(
        ctx: Context,
        taskId: String,
        status: ScheduledTaskRunStatus,
        summary: String,
        sessionId: String?,
    ) {
        val previous = ScheduledTaskStore.load(ctx).firstOrNull { it.id == taskId }
        val failures = if (status.countsAsFailure) (previous?.consecutiveFailures ?: 0) + 1 else 0
        val autoDisabled = failures >= ScheduledTask.MAX_CONSECUTIVE_FAILURES
        patch(ctx, taskId) {
            it.copy(
                lastStatus = status,
                lastSummary = summary.take(2000),
                consecutiveFailures = failures,
                autoDisabledReason = if (autoDisabled) "连续失败 $failures 次，已自动停用" else null,
                enabled = if (autoDisabled) false else it.enabled,
            )
        }
        if (autoDisabled) ScheduledTaskAlarmScheduler.scheduleNext(ctx)

        // 归档会话落到最近一次结果，便于点通知回到那次运行
        if (sessionId != null) {
            runCatching {
                val app = ctx.applicationContext as? AgyApp ?: return@runCatching
                val s = app.session.sessionOf(sessionId) ?: return@runCatching
                s.updatedAt = System.currentTimeMillis()
                app.session.save()
            }
        }

        if (previous != null) {
            runCatching {
                CronHistoryStore.record(
                    ctx = ctx,
                    taskId = taskId,
                    taskName = previous.name.ifBlank { taskId },
                    success = status.isSuccess,
                    summary = summary,
                )
            }
            notifyResult(ctx, previous, status, summary, sessionId)
        }
        Log.i(TAG, "任务 $taskId 结束：${status.wireValue} $summary")
    }

    private fun notifyResult(
        ctx: Context,
        task: ScheduledTask,
        status: ScheduledTaskRunStatus,
        summary: String,
        sessionId: String?,
    ) {
        val changed = summary.isNotBlank() && summary != task.lastSummary
        val shouldNotify = when (task.deliveryMode) {
            ScheduledTaskDeliveryMode.ALWAYS -> true
            ScheduledTaskDeliveryMode.ON_CHANGE -> status.countsAsFailure || changed
            ScheduledTaskDeliveryMode.SILENT -> status.countsAsFailure
        }
        if (!shouldNotify) return
        val title = when {
            status.countsAsFailure -> "定时任务失败 · ${task.name}"
            status == ScheduledTaskRunStatus.SKIPPED -> "定时任务跳过 · ${task.name}"
            else -> "定时任务 · ${task.name}"
        }
        val body = summary.ifBlank { "本次执行没有输出" }.take(500)
        runCatching { RunService.notifyDone(ctx, title, body, sessionId) }
    }

    // ── 会话选择 ──────────────────────────────────────────────────────────

    /**
     * ISOLATED：每次触发新建一个归档会话；
     * DEDICATED：复用该任务的专属会话（首次触发时创建，并把 id 写回任务）。
     */
    private fun resolveSession(ctx: Context, session: AgySession, task: ScheduledTask): Session {
        if (task.sessionMode == ScheduledTaskSessionMode.DEDICATED) {
            val key = task.dedicatedConversationKey
            val existing = key?.let { k -> session.sessions.firstOrNull { it.id == k } }
            if (existing != null) return existing
        }
        val title = when (task.sessionMode) {
            ScheduledTaskSessionMode.DEDICATED -> task.name.ifBlank { "定时任务" }
            ScheduledTaskSessionMode.ISOLATED ->
                "${task.name.ifBlank { "定时任务" }} · ${titleTimeFormat.format(Date())}"
        }
        val base = session.newSessionObject(title = title, workspace = session.workIndex)
        val created = if (task.sessionMode == ScheduledTaskSessionMode.ISOLATED) {
            base.copy(tags = (base.tags + ISOLATED_SESSION_TAG).distinct())
        } else {
            base
        }
        session.sessions.add(0, created)
        if (task.sessionMode == ScheduledTaskSessionMode.DEDICATED) {
            patch(ctx, task.id) { it.copy(dedicatedConversationKey = created.id) }
        } else {
            // ISOLATED 会话只保留最近 50 个，避免每次触发都无限堆积
            val isolated = session.sessions
                .filter { ISOLATED_SESSION_TAG in it.tags && it.id != created.id }
                .sortedByDescending { it.createdAt }
            if (isolated.size >= MAX_ISOLATED_SESSIONS) {
                isolated.drop(MAX_ISOLATED_SESSIONS - 1).forEach { old ->
                    runCatching { session.deleteSession(old.id) }
                }
            }
        }
        return created
    }

    // ── 工具 ──────────────────────────────────────────────────────────────

    private fun ScheduledTask.buildPrompt(): String {
        val head = prompt.trim()
        if (head.isEmpty()) return head
        return buildString {
            append("[定时任务] ")
            append(name.ifBlank { "未命名任务" })
            append("\n本次是按计划自动触发的后台运行，没有用户在场。请直接执行并给出结果；")
            append("需要用户确认或涉及付款、删除等不可逆操作时不要执行，改为在结论里说明。\n\n")
            append(head)
        }
    }

    private fun compact(text: String): String {
        val flat = text.replace(Regex("[ \\t]+"), " ").replace(Regex("\\n{2,}"), "\n").trim()
        if (flat.isEmpty()) return ""
        return if (flat.length <= SUMMARY_MAX_CHARS) flat else flat.take(SUMMARY_MAX_CHARS) + "…"
    }

    /** 读 → 改 → 写回单个任务；找不到就静默忽略（可能已被用户删掉）。 */
    private inline fun patch(ctx: Context, taskId: String, block: (ScheduledTask) -> ScheduledTask) {
        runCatching {
            synchronized(storeLock) {
                val list = ScheduledTaskStore.load(ctx)
                val idx = list.indexOfFirst { it.id == taskId }
                if (idx >= 0) {
                    val updated = list.toMutableList().apply { set(idx, block(list[idx])) }
                    ScheduledTaskStore.save(ctx, updated)
                }
            }
        }.onFailure { Log.w(TAG, "写回任务 $taskId 失败：${it.message}") }
    }

    private fun <T> onMain(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val latch = CountDownLatch(1)
        var result: T? = null
        var error: Throwable? = null
        Handler(Looper.getMainLooper()).post {
            try {
                result = block()
            } catch (t: Throwable) {
                error = t
            } finally {
                latch.countDown()
            }
        }
        if (!latch.await(30, TimeUnit.SECONDS)) {
            throw IllegalStateException("主线程无响应")
        }
        error?.let { throw it }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }
}
