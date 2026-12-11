package com.agyapp.client

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import rikka.shizuku.Shizuku

/**
 * 免 Root 环境里的"执行器"：用 Shizuku 把命令跑在 shell(uid2000) / root 身份下。
 *
 * 为什么需要它：Android 10+ SELinux 禁止 app 进程执行 app_data_file 里的 ELF
 * （把 antigravity CLI 放 filesDir 直接跑 = Permission denied）。Shizuku 起一个
 * shell/root 身份的远程进程帮我们 exec，就能绕过这个限制。
 *
 * Shizuku 由用户用 root 启动（shizuku_server 常驻），App 首次需授予 Shizuku 权限。
 */
internal object ShizukuShell {

    private const val PERMISSION_REQUEST_CODE = 4213

    /** 0=未知/服务未起，1=服务在但没权限，2=已授权可用 */
    var state by mutableStateOf(0)
        private set

    /** 最近一次状态说明（给 UI 显示）。 */
    var statusText by mutableStateOf("未检测")
        private set

    private val binderReceived = Shizuku.OnBinderReceivedListener { refresh() }
    private val binderDead = Shizuku.OnBinderDeadListener { state = 0; statusText = "Shizuku 服务已断开" }
    private val permListener = Shizuku.OnRequestPermissionResultListener { _, _ -> refresh() }

    private var inited = false

    fun init(ctx: Context) {
        if (inited) return
        inited = true
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderReceived)
            Shizuku.addBinderDeadListener(binderDead)
            Shizuku.addRequestPermissionResultListener(permListener)
        }
        refresh()
    }

    fun refresh() {
        statusText = runCatching {
            if (!Shizuku.pingBinder()) {
                state = 0
                return@runCatching "Shizuku 服务未运行（请先启动 Shizuku）"
            }
            if (Shizuku.isPreV11()) {
                state = 1
                return@runCatching "Shizuku 版本过低，请升级"
            }
            val granted = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                state = 1
                return@runCatching "Shizuku 已连接，未授权（点下方授予）"
            }
            state = 2
            "Shizuku 已授权，uid=${runCatching { Shizuku.getUid() }.getOrDefault(-1)}"
        }.getOrElse {
            state = 0
            "Shizuku 状态读取失败：${it.message}"
        }
    }

    fun isReady(): Boolean = runCatching {
        Shizuku.pingBinder() && !Shizuku.isPreV11() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /** 请求 Shizuku 权限（会弹 Shizuku 自己的授权框，需用户点允许）。 */
    fun requestPermission() {
        runCatching {
            if (!Shizuku.pingBinder()) {
                statusText = "Shizuku 服务未运行"
                return
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                refresh(); return
            }
            Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
        }.onFailure { statusText = "请求 Shizuku 权限失败：${it.message}" }
    }

    /**
     * 用 Shizuku 起一个 shell 命令进程。merge=true 时用 `2>&1` 把 stderr 合进 stdout
     * （ShizukuRemoteProcess 不支持 redirectErrorStream，只能靠 shell 重定向）。
     *
     * 注：Shizuku 13.x 把 `Shizuku.newProcess(String[], String[], String)` 标成 private，
     * 公开 API 未导出等价的"执行命令"入口，因此这里走反射调用该私有静态方法。
     * 返回值是 `ShizukuRemoteProcess`（继承 java.lang.Process），可直接当 Process 用。
     */
    fun exec(cmd: String, merge: Boolean = true): Process {
        check(isReady()) { "Shizuku 未就绪或未授权" }
        val finalCmd = if (merge) "$cmd 2>&1" else cmd
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java,
        ).apply { isAccessible = true }
        val result = m.invoke(null, arrayOf("/system/bin/sh", "-c", finalCmd), null, null)
        return result as Process
    }
}
