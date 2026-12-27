package com.agyapp.client

import android.app.Application
import android.content.Context
import android.os.PowerManager
import android.util.Log
import com.agyapp.client.scheduler.ScheduledTaskAlarmScheduler

/**
 * 进程级单例托管会话与控机 Bridge：
 * 极速省电模式：待机零驻留，Bridge 仅在 App 前台 / 任务执行中 / 虚拟屏开启时监听；
 * CLI 不做启动预热，仅在用户发消息时按需冷启动并在空闲后自动回收。
 */
class AgyApp : Application() {

    lateinit var bridge: PhoneBridgeServer
        private set

    val session: AgySession by lazy { AgySession(this) }

    @Volatile
    private var appForeground = false

    @Volatile
    private var taskRunning = false

    @Volatile
    private var vdispActive = false

    override fun onCreate() {
        super.onCreate()
        // 崩溃兜底：尽早安装（幂等），失败的异常仍会交给系统原 handler
        CrashLogger.install(this)
        AppCtx.init(this)
        // 自改版首次启动：先把主版的会话/设置拷一份过来（必须在任何 SharedPreferences 读取之前）
        runCatching { DevSeed.maybeSeed(this) }

        RuntimeEnv.load(this)
        runCatching { ShizukuShell.init(this) }
        AppPrefs.init(this)
        bridge = PhoneBridgeServer(this) {
            session.refreshRuntime()
        }
        // 读文件、上报上次崩溃：不该占启动关键路径
        Thread({ runCatching { reportPendingCrashes() } }, "agy-crash-report").apply { isDaemon = true }.start()
        // 日志清道夫：CLI 自己不轮转日志（实测 855 个文件 / 22MB），这里每 6 小时最多清一次
        Thread({ runCatching { LogJanitor.maybeRun(this) } }, "agy-log-janitor").apply { isDaemon = true }.start()
        // 插件二进制备份清理：早期 patch 逻辑会把 .orig 也当待 patch 对象，叠出多层备份
        Thread({ runCatching { PluginNet.pruneNestedBackups() } }, "agy-plugin-prune").apply { isDaemon = true }.start()
        // 失效 PTY 孤儿清理：后台一次性执行，不拖慢冷启动
        Thread({ runCatching { PtyJanitor.runOnStartup(this) } }, "agy-pty-janitor").apply { isDaemon = true }.start()
        // 定时任务：进程起来时把闹钟补回日程表。升级安装、强制停止、改系统时间之后
        // 系统会把 AlarmManager 里的待触发项清掉，不补一次用户会以为任务「不灵了」。
        Thread({ runCatching { ScheduledTaskAlarmScheduler.rescheduleAll(this) } }, "agy-scheduled-resync").apply { isDaemon = true }.start()
        // 后台每日静默检查应用更新（结果写 prefs，不弹窗）
        Thread({ runCatching { AppUpdateCheck.maybeRun(this) } }, "agy-update-check").apply { isDaemon = true }.start()
        // 旧版明文 Key 加密 + 废弃 profile 键清理（幂等，后台执行）
        Thread({ runCatching { ProviderStore.migrateLegacyIfNeeded(this) } }, "agy-legacy-secret-migrate").apply { isDaemon = true }.start()
    }

    /** 上次运行留下的崩溃记录：只打日志，不弹窗，避免干扰启动流程。 */
    private fun reportPendingCrashes() {
        runCatching {
            val pending = CrashLogger.pendingCrashes(this)
            if (pending.isNotEmpty()) {
                Log.w(
                    TAG,
                    "检测到 ${pending.size} 个未处理崩溃记录，目录 ${CrashLogger.dir(this).absolutePath}，最新 ${pending.first().absolutePath}",
                )
            }
        }
    }

    fun setForeground(fg: Boolean) {
        val was = appForeground
        if (was == fg) return
        appForeground = fg
        // 只在 后台→前台 时后台预热 ACP 常驻进程：把首条消息的冷启动（su + initialize）挪到用户输入之前
        if (fg && !was) runCatching { session.warmupAcp() }
        syncBridgeState()
    }

    fun setTaskRunning(running: Boolean) {
        taskRunning = running
        syncBridgeState()
    }

    fun setVirtualDisplayActive(active: Boolean) {
        vdispActive = active
        syncBridgeState()
    }

    @Synchronized
    fun syncBridgeState() {
        if (appForeground || taskRunning || vdispActive) {
            bridge.start()
        } else {
            bridge.stop()
        }
    }

    private companion object {
        const val TAG = "AgyApp"
    }
}

fun isPowerSaveMode(ctx: Context): Boolean = runCatching {
    (ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
}.getOrDefault(false)

fun isScreenInteractive(ctx: Context): Boolean = runCatching {
    (ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive != false
}.getOrDefault(true)
