package com.agyapp.client.virtualdisplay

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import android.util.Log
import com.agyapp.client.ErrorLogStore
import com.agyapp.client.RuntimeEnv
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal object VirtualDisplaySurfaceProtocol {
    const val VERSION = 1
    const val HEALTH_AUTHORITY = com.agyapp.client.BuildConfig.APPLICATION_ID + ".vdisp"
    const val VIRTUAL_DISPLAY_SURFACE_METHOD = "virtual_display_surface"
    const val EXTRA_PROTOCOL_VERSION = "protocol_version"
    const val EXTRA_SURFACE_TOKEN = "surface_token"
    const val EXTRA_SURFACE = "surface"

    fun request(): Bundle = Bundle().apply {
        putInt(EXTRA_PROTOCOL_VERSION, VERSION)
    }

    fun hasSupportedVersion(extras: Bundle?): Boolean =
        extras?.getInt(EXTRA_PROTOCOL_VERSION, -1) == VERSION
}

/**
 * 跨进程传递虚拟屏 Surface 的 ContentProvider（参考 Eta AgentAccessibilityHealthProvider）。
 * 仅允许 SYSTEM_UID (1000) / ROOT_UID (0) 消费一次性 token 获取 Parcelable Surface。
 */
class VirtualDisplaySurfaceProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val callingUid = Binder.getCallingUid()
        if (
            (callingUid == Process.SYSTEM_UID || callingUid == Process.ROOT_UID) &&
            method == VirtualDisplaySurfaceProtocol.VIRTUAL_DISPLAY_SURFACE_METHOD &&
            VirtualDisplaySurfaceProtocol.hasSupportedVersion(extras)
        ) {
            val token = extras?.getString(VirtualDisplaySurfaceProtocol.EXTRA_SURFACE_TOKEN).orEmpty()
            val surface = VirtualDisplaySurfaceRegistry.consume(token)
            return Bundle().apply {
                putInt(VirtualDisplaySurfaceProtocol.EXTRA_PROTOCOL_VERSION, VirtualDisplaySurfaceProtocol.VERSION)
                if (surface != null) {
                    putParcelable(VirtualDisplaySurfaceProtocol.EXTRA_SURFACE, surface)
                }
            }
        }
        return Bundle().apply {
            putInt(VirtualDisplaySurfaceProtocol.EXTRA_PROTOCOL_VERSION, VirtualDisplaySurfaceProtocol.VERSION)
        }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}

/**
 * 独立的 Root 长驻子进程管理器（替代 Eta ShellProcessSupervisor）。
 * 直接起 su 子进程并保持 stdin/stdout 管道，禁止在免 Root 时转去 Shizuku。
 */
internal class RootShellProcess(
    private val rootAvailable: () -> Boolean = { RootAccess.isGranted },
) {
    private val closing = AtomicBoolean(false)
    private val tracked = ConcurrentHashMap.newKeySet<java.lang.Process>()

    fun startShellProcess(mode: String, command: String, mergeStderr: Boolean = true): java.lang.Process? {
        if (closing.get()) return null
        if (mode == "root" && !rootAvailable()) return null
        val suCandidates = listOf("/system/bin/su", "/debug_ramdisk/su", "/system/xbin/su", "su")
        for (su in suCandidates) {
            try {
                val pb = ProcessBuilder(su, "-c", command).redirectErrorStream(mergeStderr)
                val p = pb.start()
                tracked.add(p)
                return p
            } catch (_: IOException) {
                // try next su candidate
            }
        }
        return null
    }

    fun beginClosing() {
        closing.set(true)
    }

    fun terminateAndReap(proc: java.lang.Process) {
        runCatching { proc.destroy() }
        val exited = runCatching { proc.waitFor(500L, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        if (!exited) {
            runCatching { proc.destroyForcibly() }
            runCatching { proc.waitFor(500L, TimeUnit.MILLISECONDS) }
        }
        tracked.remove(proc)
    }

    fun reapProcess(proc: java.lang.Process) {
        runCatching { proc.waitFor(300L, TimeUnit.MILLISECONDS) }
        tracked.remove(proc)
    }

    fun unregisterProcess(proc: java.lang.Process) {
        tracked.remove(proc)
    }
}

internal object RootAccess {
    val isGranted: Boolean
        get() = RuntimeEnv.rootMode
}

internal object DeviceToolContract {
    private val pkgRe = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")

    fun appUserId(ctx: Context): Int = Process.myUid() / 100_000

    fun quote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    fun validPackageName(pkg: String): Boolean = pkgRe.matches(pkg.trim())
}

internal data class RootCommandOutcome(
    val ok: Boolean,
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
)

internal class BoundedRootCommandExecutor(
    @Suppress("UNUSED_PARAMETER") logger: Any? = null,
    private val rootAvailable: () -> Boolean = { RootAccess.isGranted },
) {
    fun execute(command: String, timeoutMillis: Long = 5_000L): RootCommandOutcome {
        if (!rootAvailable()) {
            return RootCommandOutcome(false, -1, "", "ROOT_UNAVAILABLE")
        }
        val sup = RootShellProcess(rootAvailable = rootAvailable)
        val p = sup.startShellProcess("root", command, mergeStderr = true)
            ?: return RootCommandOutcome(false, -1, "", "PROCESS_START_FAILED")
        return try {
            val out = p.inputStream.bufferedReader().readText()
            val finished = p.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)
            val code = if (finished) p.exitValue() else -1
            RootCommandOutcome(finished && code == 0, code, out, if (finished) "" else "TIMEOUT")
        } catch (e: Exception) {
            RootCommandOutcome(false, -1, "", e.safeLogType())
        } finally {
            sup.beginClosing()
            if (p.isAlive) sup.terminateAndReap(p) else sup.reapProcess(p)
            sup.unregisterProcess(p)
        }
    }

    fun close() = Unit
}

internal object AndroidAgentLogger {
    private const val TAG = "agy"
    private val throttleMap = ConcurrentHashMap<String, Long>()

    fun info(msg: String) {
        Log.i(TAG, "[vdisp] $msg")
    }

    fun warn(msg: String) {
        Log.w(TAG, "[vdisp] $msg")
        ErrorLogStore.record("vdisp", msg)
    }

    fun warnThrottled(key: String, intervalMs: Long = 10_000L, msg: () -> String) {
        val now = System.currentTimeMillis()
        val prev = throttleMap[key] ?: 0L
        if (now - prev >= intervalMs) {
            throttleMap[key] = now
            warn(msg())
        }
    }

    fun debug(msg: () -> String) {
        Log.d(TAG, "[vdisp] ${msg()}")
    }
}

internal fun Throwable.safeLogType(): String = this::class.java.simpleName
