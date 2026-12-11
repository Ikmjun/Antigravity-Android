package com.agyapp.client

import android.content.Context
import java.io.File

/**
 * 默认工作区与路径根，用于开源版：不再硬编码任何个人机器上的绝对路径。
 * 根目录优先取应用外部私有目录 `/sdcard/Android/data/<pkg>/files`，
 * 不存在时退回应用内部 filesDir。
 */
internal object DefaultWorkspaces {

    /** 默认工作区根：外部私有目录（README 可见、便于用户放项目）；不可用则回退内部目录。 */
    fun root(ctx: Context): String {
        val ext = ctx.getExternalFilesDir(null)
        return (ext ?: File(ctx.filesDir, "workspace")).absolutePath
    }

    /** 首次启动时写入的少量示例工作区。 */
    fun seed(ctx: Context): List<Pair<String, String>> {
        val root = root(ctx)
        return listOf(
            "默认工作区" to root,
            "下载目录" to "/sdcard/Download",
        )
    }
}
