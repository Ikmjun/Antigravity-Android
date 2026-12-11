package com.agyapp.client

import android.content.Context
import java.io.File

/**
 * 运行时环境：决定 CLI / 账号 / 插件落点，以及命令用哪种身份执行。
 *
 * 两种环境：
 *  - **Root 环境**（默认）：落点 /data/local/tmp/agy，命令经 su 以 root 执行，全功能
 *    （能跑 antigravity 原生二进制、改系统、装插件）。
 *  - **免 Root 环境**：落点 App 私有目录 filesDir/agy，命令用 /system/bin/sh 以 App 自身
 *    身份执行，不调用 su、不需要任何 root 权限。文件/账号/插件「管理」类操作可正常用；
 *    但**执行 antigravity 原生二进制 / 插件 CLI 这类 aarch64 ELF 仍需 shizuku（shell 身份）**
 *    —— Android 10+ 的 SELinux 禁止 app 进程执行 app_data_file，这是系统限制、非本 App 能绕。
 */
internal object RuntimeEnv {

    private const val ROOT_HOME = "/data/local/tmp/agy/home"
    private const val ROOT_NATIVE = "/data/local/tmp/agy/bin/antigravity"
    private const val PREFS = "agy_settings"
    private const val KEY_ROOT = "run_root_mode"

    @Volatile
    var rootMode: Boolean = true
        private set

    /** 启动时从 SharedPreferences 读一次；默认 root。 */
    fun load(ctx: Context) {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        rootMode = sp.getBoolean(KEY_ROOT, true)
    }

    fun setRootMode(ctx: Context, value: Boolean) {
        rootMode = value
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ROOT, value).apply()
        // 落点变化：如果切到免 root，确保沙箱目录存在
        if (!value) runCatching { sandboxRoot().mkdirs() }
    }

    private fun sandboxRoot(): File = File(AppCtx.get()?.filesDir ?: File("/data/data/com.agyapp.client/files"), "agy")

    fun homeDir(): String =
        if (rootMode) ROOT_HOME else File(sandboxRoot(), "home").absolutePath

    fun nativeBin(): String =
        if (rootMode) ROOT_NATIVE else File(sandboxRoot(), "bin/antigravity").absolutePath

    /** agy 根目录（home 的上一级），用于放 bin/tmp 等。 */
    fun agyRoot(): String =
        if (rootMode) "/data/local/tmp/agy" else sandboxRoot().absolutePath

    /**
     * 统一执行入口：把整条 shell 命令交给子进程。
     *  - root 模式：逐个尝试 SU_CANDIDATES；
     *  - 免 root：直接用 /system/bin/sh 以 App 身份执行。
     * merge=true 时合并 stderr 到 stdout（保持旧 execSu 行为）。
     */
    fun exec(cmd: String, merge: Boolean = true): Process {
        if (!rootMode) {
            if (ShizukuShell.isReady()) {
                return ShizukuShell.exec(cmd, merge)
            }
            return ProcessBuilder("/system/bin/sh", "-c", cmd).redirectErrorStream(merge).start()
        }
        var last: java.io.IOException? = null
        for (path in SU_CANDIDATES) {
            try {
                return ProcessBuilder(path, "-c", cmd).redirectErrorStream(merge).start()
            } catch (e: java.io.IOException) {
                last = e
            }
        }
        throw last ?: java.io.IOException("找不到可执行的 su")
    }

    /** 免 root 下命令是否真正可执行：需 Shizuku 就绪（否则退回 app 身份只能做非执行操作）。 */
    fun noRootCanExec(): Boolean = ShizukuShell.isReady()

    /** 是否可能执行原生二进制（root 恒可；免 root 需 Shizuku 授权就绪）。 */
    fun canExecNative(): Boolean = rootMode || ShizukuShell.isReady()
}
