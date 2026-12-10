package com.agyapp.client

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.AnnotatedString

/**
 * 聊天界面的「动作层」：复制、打开文件/链接、附件入库。
 *
 * 这些都是跟布局无关的副作用，之前全塞在 AgyScreen 那个 1100 行的 composable 里，
 * 改一次权限流程得先翻半天。搬出来之后 ChatScreen 只负责画。
 */
internal class ChatActions(
    private val ctx: Context,
    private val clipboard: ClipboardManager,
) {
    /** 提示条：由 ChatScreen 在每帧把局部 showToast 挂上来，避免这里持有 Compose 作用域 */
    var onToast: (String) -> Unit = {}

    /** 等系统权限框回来后要打开的那个文件 */
    var pendingOpenFile by mutableStateOf<String?>(null)
        private set

    /** 没有「所有文件访问」权限时，弹 COUI 引导卡 */
    var showAllFilesHint by mutableStateOf(false)
        private set

    fun copy(text: String) {
        clipboard.setText(AnnotatedString(text))
        onToast("已复制")
    }

    fun dismissAllFilesHint() {
        showAllFilesHint = false
        pendingOpenFile = null
    }

    /** 系统权限框的结果：拿到了就接着打开，没拿到就告诉用户 */
    fun onStoragePermissionResult(granted: Boolean) {
        val target = pendingOpenFile
        pendingOpenFile = null
        if (target == null) return
        if (granted) {
            if (!openLocalFile(ctx, target) && !hasAllFilesAccess()) showAllFilesHint = true
        } else {
            onToast("没有存储权限，打不开这个文件")
        }
    }

    /**
     * 点消息里的文件：没有存储权限时先按系统流程申请，拿到后自动重试，不用 root。
     * [requestStoragePermissions] 就是 ChatScreen 里那个 RequestMultiplePermissions launcher。
     */
    fun openFile(raw: String, requestStoragePermissions: (Array<String>) -> Unit) {
        val trimmed = raw.trim()
        val missing = missingStoragePermissions(ctx)
        if (missing.isNotEmpty()) {
            // 首次点文件：走系统权限框；授权结果在 onStoragePermissionResult 里接着打开
            pendingOpenFile = trimmed
            requestStoragePermissions(missing.toTypedArray())
            return
        }
        if (openLocalFile(ctx, trimmed)) return
        if (!hasAllFilesAccess()) {
            // Android 11+ 读下载目录里的文档要用户在设置里给「所有文件访问」
            pendingOpenFile = trimmed
            showAllFilesHint = true
            return
        }
        val display = trimmed.removePrefix("file://")
        clipboard.setText(AnnotatedString(display))
        onToast("打不开该文件，已复制路径: ${display.substringAfterLast('/')}")
    }

    /** markdown 里的链接：http(s) 交系统浏览器，本地路径交给对应 App */
    fun uriHandler(requestStoragePermissions: (Array<String>) -> Unit): UriHandler = object : UriHandler {
        override fun openUri(uri: String) {
            val trimmed = uri.trim()
            if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                val ok = runCatching {
                    ctx.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(trimmed))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }.isSuccess
                if (!ok) {
                    clipboard.setText(AnnotatedString(trimmed))
                    onToast("无法打开链接，已复制")
                }
            } else {
                // 本地文件：交给系统用对应 App 打开（mp4 → 播放器，docx → WPS…）
                openFile(trimmed, requestStoragePermissions)
            }
        }
    }

    /** 附件入列：最多 8 个，单个超过 20MB 直接丢弃并提示 */
    fun addAttachments(target: MutableList<Uri>, uris: List<Uri>) {
        if (uris.isEmpty()) return
        var skippedLarge = false
        var hitLimit = false
        for (u in uris) {
            if (target.size >= MAX_ATTACHMENTS) {
                hitLimit = true
                break
            }
            val size = runCatching {
                ctx.contentResolver.query(u, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getLong(0) else -1L
                } ?: -1L
            }.getOrDefault(-1L)
            if (size > MAX_ATTACHMENT_BYTES) {
                skippedLarge = true
                continue
            }
            target.add(u)
        }
        when {
            hitLimit -> onToast("最多 $MAX_ATTACHMENTS 个附件")
            skippedLarge -> onToast("文件过大，未添加")
        }
    }

    private companion object {
        const val MAX_ATTACHMENTS = 8
        const val MAX_ATTACHMENT_BYTES = 20L * 1024 * 1024
    }
}
