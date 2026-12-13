package com.agyapp.client

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.util.concurrent.atomic.AtomicLong

data class UiNodeInfo(
    val id: Int,
    val pkg: String,
    val className: String,
    val text: String,
    val desc: String,
    val viewId: String,
    val bounds: Rect,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val checkable: Boolean,
    val checked: Boolean,
    val node: AccessibilityNodeInfo? = null,
) {
    val cx: Int get() = bounds.centerX()
    val cy: Int get() = bounds.centerY()
}

/**
 * 共享最近一次界面快照（无障碍或 View Hierarchy 兜底共用），供 click / find / SoM 绘图读取。
 */
object UiSnapshotHolder {
    @Volatile
    var nodes: List<UiNodeInfo> = emptyList()
        private set

    @Volatile
    var targetPkg: String = ""
        private set

    @Volatile
    var targetBounds: Rect = Rect()
        private set

    @Volatile
    var engine: String = "none"
        private set

    fun update(engine: String, pkg: String, bounds: Rect, list: List<UiNodeInfo>) {
        this.engine = engine
        this.targetPkg = pkg
        this.targetBounds = Rect(bounds)
        this.nodes = list
    }

    fun clear() {
        engine = "none"
        targetPkg = ""
        targetBounds = Rect()
        nodes = emptyList()
    }

    fun findById(id: Int): UiNodeInfo? = nodes.firstOrNull { it.id == id }
}

/**
 * 多窗口无障碍控机服务：
 * - 自动隔离左屏 / 自身包名窗口，只抓取目标应用；
 * - 实时检测银行/支付窗口并硬拦截；
 * - 支持直接 ACTION_CLICK、ACTION_SET_TEXT 注入中文及自动定位「发送」键。
 */
class AgyAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeInstance = this
        instance = this
        bumpSignature()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val ev = event ?: return
        val pkg = ev.packageName?.toString().orEmpty()
        if (pkg == packageName) return
        when (ev.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                if (recording && !SecurityGuard.isBlockedTarget(pkg)) {
                    recordClickEvent(ev, pkg)
                }
                bumpSignature()
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED,
            -> {
                if (pkg.isNotEmpty()) lastPkg = pkg
                bumpSignature()
            }
        }
    }

    private fun recordClickEvent(ev: AccessibilityEvent, pkg: String) {
        val src = ev.source
        val label = src?.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            ?: src?.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            ?: ev.text?.firstOrNull()?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            ?: ""
        if (SecurityGuard.isBlockedScreenText(label)) return
        synchronized(recordLock) {
            if (pkg.isNotEmpty() && pkg != lastRecordedPkg) {
                recordedSteps.add("open:$pkg")
                lastRecordedPkg = pkg
            }
            if (label.isNotEmpty()) {
                val step = "click:${label.replace("->", " ").take(24)}"
                if (recordedSteps.lastOrNull() != step) recordedSteps.add(step)
            } else if (src != null) {
                val r = Rect()
                src.getBoundsInScreen(r)
                if (r.width() > 4 && r.height() > 4) {
                    recordedSteps.add("tap:${r.centerX()},${r.centerY()}")
                }
            }
        }
    }

    override fun onInterrupt() {
        instance = null
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun targetWindow(): Pair<AccessibilityWindowInfo?, AccessibilityNodeInfo?> {
        val selfPkg = packageName
        val appWindows = windows.orEmpty().filter { win ->
            val root = win.root
            val pkg = root?.packageName?.toString().orEmpty()
            if (pkg == selfPkg) return@filter false
            if (win.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) return@filter false
            if (win.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) return@filter false
            if (pkg == "com.android.systemui") {
                val r = Rect()
                win.getBoundsInScreen(r)
                if (r.height() < 260) return@filter false
            }
            win.type == AccessibilityWindowInfo.TYPE_APPLICATION || win.isActive || win.isFocused
        }
        val picked = appWindows.firstOrNull { it.isFocused && it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            ?: appWindows.firstOrNull { it.isActive && it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            ?: appWindows.maxByOrNull {
                val r = Rect()
                it.getBoundsInScreen(r)
                r.width().toLong() * r.height().toLong()
            }
        if (picked != null) {
            val root = picked.root
            if (root != null) return picked to root
        }
        val fallback = rootInActiveWindow
        if (fallback != null && fallback.packageName?.toString() != selfPkg) {
            return null to fallback
        }
        return null to null
    }

    fun currentSig(): String {
        val (win, root) = targetWindow()
        val pkg = root?.packageName?.toString().orEmpty().ifEmpty { lastPkg }
        val winId = win?.id ?: -1
        return "$pkg:$winId:${sigCounter.get()}"
    }

    fun currentTargetBounds(): Rect {
        val (win, root) = targetWindow()
        val r = Rect()
        if (win != null) {
            win.getBoundsInScreen(r)
        } else if (root != null) {
            root.getBoundsInScreen(r)
        }
        return r
    }

    fun captureUiText(): String {
        val (win, root) = targetWindow()
        if (root == null) return ""
        val pkg = root.packageName?.toString().orEmpty()
        val winTitle = win?.title?.toString().orEmpty()
        if (SecurityGuard.isBlockedTarget(pkg) || SecurityGuard.isBlockedTarget(winTitle)) {
            UiSnapshotHolder.clear()
            return "[SECURITY_BLOCKED]"
        }

        val winRect = Rect()
        if (win != null) win.getBoundsInScreen(winRect) else root.getBoundsInScreen(winRect)

        val out = ArrayList<UiNodeInfo>(64)
        var blockedHit: String? = null
        val absorbed = ArrayList<Pair<Rect, String>>()

        fun collectText(n: AccessibilityNodeInfo, depth: Int, acc: MutableList<String>) {
            if (depth > 2 || acc.size >= 3) return
            val t = n.text?.toString()?.trim().orEmpty()
            val d = n.contentDescription?.toString()?.trim().orEmpty()
            if (t.isNotEmpty() && !acc.contains(t)) acc.add(t)
            if (d.isNotEmpty() && !acc.contains(d)) acc.add(d)
            for (i in 0 until n.childCount) {
                val c = n.getChild(i) ?: continue
                if (!c.isClickable && !c.isEditable) {
                    collectText(c, depth + 1, acc)
                }
            }
        }

        fun dfs(node: AccessibilityNodeInfo, depth: Int) {
            if (blockedHit != null || depth > 42 || out.size >= 150) return
            if (!node.isVisibleToUser) return

            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.width() <= 1 || rect.height() <= 1) return

            var text = node.text?.toString()?.replace('\n', ' ')?.trim().orEmpty()
            var desc = node.contentDescription?.toString()?.replace('\n', ' ')?.trim().orEmpty()
            val hint = node.hintText?.toString()?.replace('\n', ' ')?.trim().orEmpty()
            if (text.isEmpty() && hint.isNotEmpty() && node.isEditable) text = hint

            if (SecurityGuard.isBlockedScreenText(text) || SecurityGuard.isBlockedScreenText(desc)) {
                blockedHit = text.ifEmpty { desc }
                return
            }

            val clickable = node.isClickable
            val editable = node.isEditable
            val scrollable = node.isScrollable
            val checkable = node.isCheckable

            if (clickable && text.isEmpty() && desc.isEmpty()) {
                val acc = ArrayList<String>(3)
                collectText(node, 0, acc)
                if (acc.isNotEmpty()) {
                    text = acc.joinToString(" | ").take(64)
                    acc.forEach { absorbed.add(rect to it) }
                }
            }

            val viewId = node.viewIdResourceName?.substringAfterLast('/')?.trim().orEmpty()
            val cls = node.className?.toString()?.substringAfterLast('.')?.trim().orEmpty()
            val meaningful = editable || clickable || checkable || text.isNotEmpty() || desc.isNotEmpty() || scrollable

            val dupAbsorbed = !clickable && !editable && text.isNotEmpty() &&
                absorbed.any { (pRect, pTxt) -> pTxt == text && pRect.contains(rect.centerX(), rect.centerY()) }

            if (meaningful && !dupAbsorbed && (rect.width() < winRect.width() || rect.height() < winRect.height() || editable || text.isNotEmpty() || desc.isNotEmpty())) {
                out.add(
                    UiNodeInfo(
                        id = out.size + 1,
                        pkg = node.packageName?.toString().orEmpty().ifEmpty { pkg },
                        className = cls,
                        text = text.take(48),
                        desc = desc.take(48),
                        viewId = viewId,
                        bounds = rect,
                        clickable = clickable,
                        editable = editable,
                        scrollable = scrollable,
                        checkable = checkable,
                        checked = node.isChecked,
                        node = node,
                    ),
                )
            }

            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                dfs(child, depth + 1)
            }
        }

        dfs(root, 0)
        if (blockedHit != null) {
            UiSnapshotHolder.clear()
            return "[SECURITY_BLOCKED]"
        }
        if (out.isEmpty()) {
            return ""
        }

        UiSnapshotHolder.update("a11y", pkg, winRect, out)
        return formatNodes("a11y", pkg, winRect, out)
    }

    fun clickNode(id: Int): String {
        val item = UiSnapshotHolder.findById(id) ?: return "NOT_FOUND"
        if (SecurityGuard.isBlockedTarget(item.pkg) || SecurityGuard.isBlockedScreenText(item.text)) {
            return "[SECURITY_BLOCKED]"
        }
        val n = item.node
        if (n != null && n.refresh()) {
            var cur: AccessibilityNodeInfo? = n
            for (hop in 0..4) {
                if (cur == null) break
                if (cur.isClickable && cur.isEnabled) {
                    if (cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        return "CLICKED_A11Y ${item.cx} ${item.cy}"
                    }
                }
                cur = cur.parent
            }
        }
        return "FALLBACK_TAP ${item.cx} ${item.cy}"
    }

    fun setNodeText(id: Int, text: String): String {
        val item = UiSnapshotHolder.findById(id) ?: return "NOT_FOUND"
        if (SecurityGuard.isBlockedTarget(item.pkg)) return "[SECURITY_BLOCKED]"
        val n = item.node ?: return "FAIL"
        if (!n.refresh()) return "FAIL"

        val editNode = findEditableTarget(n) ?: return "FAIL"
        editNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return if (editNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            "SET_TEXT_OK"
        } else {
            "FAIL"
        }
    }

    private fun findEditableTarget(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val c = node.getChild(i) ?: continue
            if (c.isEditable) return c
        }
        var p = node.parent
        for (hop in 0..2) {
            if (p == null) break
            if (p.isEditable) return p
            p = p.parent
        }
        return node
    }

    fun findNode(query: String, role: String, checkChat: Boolean): String {
        captureUiText()
        val list = UiSnapshotHolder.nodes
        if (list.isEmpty()) return "NOT_FOUND"

        if (role == "edit") {
            val edit = list.lastOrNull { it.editable } ?: return "NOT_FOUND"
            return "FOUND ${edit.id} ${edit.cx} ${edit.cy}"
        }

        val q = query.trim()
        if (q.isEmpty()) return "NOT_FOUND"

        if (checkChat) {
            val wb = UiSnapshotHolder.targetBounds
            val topLimit = wb.top + (wb.height() * 0.25f).toInt()
            val hasEdit = list.any { it.editable }
            val inHeader = list.any { it.cy <= topLimit && (it.text.contains(q, true) || it.desc.contains(q, true)) }
            if (hasEdit && inHeader) return "ALREADY_OPEN"
        }

        val exact = list.firstOrNull {
            (it.text.equals(q, true) || it.desc.equals(q, true)) && (it.clickable || !it.editable)
        } ?: list.firstOrNull { it.text.equals(q, true) || it.desc.equals(q, true) }
        if (exact != null) return "FOUND ${exact.id} ${exact.cx} ${exact.cy}"

        val partial = list.filter { it.text.contains(q, true) || it.desc.contains(q, true) }
            .minByOrNull { (if (it.clickable) 0 else 1000) + (it.text.length + it.desc.length) }
        if (partial != null) return "FOUND ${partial.id} ${partial.cx} ${partial.cy}"

        return "NOT_FOUND"
    }

    fun clickSend(): String {
        val candidates = ArrayList<Pair<AccessibilityNodeInfo, Rect>>()
        val selfPkg = packageName

        fun scan(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 32 || !node.isVisibleToUser) return
            val txt = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val vid = node.viewIdResourceName?.lowercase().orEmpty()
            val isSendWord = txt.equals("发送", true) || txt.equals("Send", true) || txt.equals("传送", true) ||
                desc.equals("发送", true) || desc.equals("Send", true)
            val isSendId = (vid.endsWith("send") || vid.contains("btn_send") || vid.contains("send_btn")) &&
                !vid.contains("voice") && !vid.contains("emoji") && !vid.contains("more")
            if ((isSendWord || isSendId) && node.isEnabled) {
                val r = Rect()
                node.getBoundsInScreen(r)
                if (r.width() > 10 && r.height() > 10) {
                    candidates.add(node to r)
                }
            }
            for (i in 0 until node.childCount) {
                scan(node.getChild(i), depth + 1)
            }
        }

        val (win, root) = targetWindow()
        if (root != null) {
            val pkg = root.packageName?.toString().orEmpty()
            if (SecurityGuard.isBlockedTarget(pkg)) return "[SECURITY_BLOCKED]"
            scan(root, 0)
        }
        windows.orEmpty().filter {
            it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD &&
                it.root?.packageName?.toString() != selfPkg
        }.forEach { scan(it.root, 0) }

        val best = candidates.maxByOrNull { it.second.centerY() * 10000L + it.second.centerX() } ?: return "NOT_FOUND"
        val (node, rect) = best
        var cur: AccessibilityNodeInfo? = node
        for (hop in 0..3) {
            if (cur == null) break
            if (cur.isClickable && cur.isEnabled && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return "SENT_A11Y ${rect.centerX()} ${rect.centerY()}"
            }
            cur = cur.parent
        }
        return "FALLBACK_TAP ${rect.centerX()} ${rect.centerY()}"
    }

    data class GestureResult(val ok: Boolean)

    fun gestureTap(
        x: Float,
        y: Float,
        durationMs: Long = 80L,
        displayId: Int = android.view.Display.DEFAULT_DISPLAY,
    ): GestureResult {
        val path = android.graphics.Path().apply { moveTo(x, y) }
        val stroke = android.accessibilityservice.GestureDescription.StrokeDescription(
            path,
            0L,
            durationMs.coerceAtLeast(1L),
        )
        val desc = android.accessibilityservice.GestureDescription.Builder()
            .setDisplayId(displayId)
            .addStroke(stroke)
            .build()
        val latch = java.util.concurrent.CountDownLatch(1)
        var ok = false
        val dispatched = dispatchGesture(
            desc,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: android.accessibilityservice.GestureDescription?) {
                    ok = true
                    latch.countDown()
                }
                override fun onCancelled(gestureDescription: android.accessibilityservice.GestureDescription?) {
                    ok = false
                    latch.countDown()
                }
            },
            null,
        )
        if (!dispatched) return GestureResult(false)
        runCatching { latch.await((durationMs + 2000L).coerceAtLeast(2500L), java.util.concurrent.TimeUnit.MILLISECONDS) }
        return GestureResult(ok)
    }

    fun gestureSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long = 300L,
        displayId: Int = android.view.Display.DEFAULT_DISPLAY,
    ): GestureResult {
        val path = android.graphics.Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = android.accessibilityservice.GestureDescription.StrokeDescription(
            path,
            0L,
            durationMs.coerceAtLeast(1L),
        )
        val desc = android.accessibilityservice.GestureDescription.Builder()
            .setDisplayId(displayId)
            .addStroke(stroke)
            .build()
        val latch = java.util.concurrent.CountDownLatch(1)
        var ok = false
        val dispatched = dispatchGesture(
            desc,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: android.accessibilityservice.GestureDescription?) {
                    ok = true
                    latch.countDown()
                }
                override fun onCancelled(gestureDescription: android.accessibilityservice.GestureDescription?) {
                    ok = false
                    latch.countDown()
                }
            },
            null,
        )
        if (!dispatched) return GestureResult(false)
        runCatching { latch.await((durationMs + 2000L).coerceAtLeast(2500L), java.util.concurrent.TimeUnit.MILLISECONDS) }
        return GestureResult(ok)
    }

    companion object {
        @Volatile
        private var activeInstance: AgyAccessibilityService? = null

        fun current(): AgyAccessibilityService? = activeInstance
        @Volatile
        var instance: AgyAccessibilityService? = null
            private set

        private val sigCounter = AtomicLong(0)
        private val sigLock = Object()
        @Volatile
        private var lastPkg: String = ""

        @Volatile
        var recording: Boolean = false
            private set

        private val recordLock = Any()
        private val recordedSteps = ArrayList<String>()
        private var lastRecordedPkg: String = ""

        fun startRecording() {
            synchronized(recordLock) {
                recordedSteps.clear()
                lastRecordedPkg = ""
                recording = true
            }
        }

        fun stopRecording(): String {
            synchronized(recordLock) {
                recording = false
                if (recordedSteps.isEmpty()) return ""
                val joined = recordedSteps.joinToString(" -> ")
                recordedSteps.clear()
                return "phone-ctl flow \"$joined\""
            }
        }

        fun isReady(): Boolean = instance != null

        fun bumpSignature() {
            sigCounter.incrementAndGet()
            synchronized(sigLock) { sigLock.notifyAll() }
        }

        fun waitChange(prevSig: String, maxMs: Long): Boolean {
            val svc = instance ?: return false
            val deadline = System.currentTimeMillis() + maxMs.coerceIn(50L, 5000L)
            while (System.currentTimeMillis() < deadline) {
                if (svc.currentSig() != prevSig) return true
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) break
                synchronized(sigLock) {
                    runCatching { sigLock.wait(left.coerceAtMost(150L)) }
                }
            }
            return svc.currentSig() != prevSig
        }

        fun formatNodes(engine: String, pkg: String, winRect: Rect, list: List<UiNodeInfo>): String {
            val sb = StringBuilder()
            sb.append("TARGET_ENGINE=").append(engine)
                .append(" pkg=").append(pkg.ifEmpty { "unknown" })
                .append(" bounds=").append(winRect.left).append(',').append(winRect.top)
                .append(',').append(winRect.right).append(',').append(winRect.bottom)
                .append('\n')
            list.forEach { n ->
                val tags = buildList {
                    if (n.editable) add("edit")
                    if (n.clickable) add("click")
                    if (n.checkable) add(if (n.checked) "checked" else "check")
                    if (n.scrollable) add("scroll")
                }.joinToString(",").ifEmpty { "view" }
                val label = when {
                    n.text.isNotEmpty() && n.desc.isNotEmpty() && n.text != n.desc -> "${n.text} (${n.desc})"
                    n.text.isNotEmpty() -> n.text
                    n.desc.isNotEmpty() -> n.desc
                    n.viewId.isNotEmpty() -> "#${n.viewId}"
                    else -> n.className
                }
                sb.append('[').append(n.id).append("] {")
                    .append(tags).append("} \"")
                    .append(label.replace('"', '\''))
                    .append("\" (").append(n.cx).append(',').append(n.cy).append(") [")
                    .append(n.bounds.left).append(',').append(n.bounds.top)
                    .append(',').append(n.bounds.right).append(',').append(n.bounds.bottom)
                    .append("]\n")
            }
            return sb.toString().trimEnd()
        }
    }
}
