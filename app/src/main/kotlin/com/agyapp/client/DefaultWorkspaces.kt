package com.agyapp.client

import android.content.Context
import java.io.File

/**
 * 默认工作区与路径根，用于开源版：不再硬编码任何个人机器上的绝对路径。
 *
 * 新装用户：工作区根放在用户可见的 `Documents/agyapp`（文件管理器能打开、方便丢项目文件）；
 * 没有权限时回落到应用外部私有目录 `/sdcard/Android/data/<pkg>/files`，再不行退回内部 `filesDir/workspace`。
 * 老用户：外部私有目录里已经有工作区（存在 AGENTS.md）→ 继续用原路径，避免工作区被「搬家」。
 */
internal object DefaultWorkspaces {

    /** 新装用户的默认工作区根（用户可见）。 */
    private const val DOCS_ROOT = "/sdcard/Documents/agyapp"

    private fun shq(s: String) = "'" + s.replace("'", "'\\''") + "'"

    @Volatile
    private var cachedRoot: String? = null

    /** 默认工作区根：优先 Documents/agyapp，其次外部私有目录，最后内部目录。结果缓存，避免反复 su。 */
    fun root(ctx: Context): String {
        cachedRoot?.let { return it }
        val legacy = ctx.getExternalFilesDir(null)?.absolutePath
        // 老用户：外部私有目录里已有工作区内容（首次发消息时会写入 AGENTS.md）→ 保持原路径
        val resolved = when {
            legacy != null && File(legacy, "AGENTS.md").exists() -> legacy
            ensureDir(DOCS_ROOT) -> DOCS_ROOT
            else -> legacy ?: File(ctx.filesDir, "workspace").absolutePath
        }
        cachedRoot = resolved
        return resolved
    }

    /** 新建并确认目录可写：root 模式用 su（/sdcard 对应用身份可能受限），否则直接 mkdirs。 */
    private fun ensureDir(path: String): Boolean = runCatching {
        if (RuntimeEnv.rootMode) {
            val p = RuntimeEnv.exec(
                "mkdir -p ${shq(path)} && chmod 755 ${shq(path)} 2>/dev/null; test -d ${shq(path)}",
            )
            p.waitFor()
            File(path).isDirectory
        } else {
            val dir = File(path)
            (dir.isDirectory || dir.mkdirs()) && dir.canWrite()
        }
    }.getOrDefault(false)

    /** 首次启动时写入的少量示例工作区。 */
    fun seed(ctx: Context): List<Pair<String, String>> {
        val root = root(ctx)
        return listOf(
            "默认工作区" to root,
            "下载目录" to "/sdcard/Download",
        )
    }
}
