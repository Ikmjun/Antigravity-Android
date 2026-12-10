package com.agyapp.client

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.MimeTypeMap
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// SkillService：Skills、MCP、插件、子代理与 CLI 配置同步
    // ---------- CLI 配置同步 ----------

internal fun AgySession.proxyEnvPrefix(): String {
        val p = proxyUrl.trim()
        if (p.isEmpty()) return ""
        val q = shq(p)
        return "HTTPS_PROXY=$q HTTP_PROXY=$q ALL_PROXY=$q https_proxy=$q http_proxy=$q all_proxy=$q "
    }

internal fun AgySession.loadCliSettingsFromPrefs(prefs: android.content.SharedPreferences) {
        if (prefs.contains("tool_permission")) {
            toolPermission = prefs.getString("tool_permission", "request-review") ?: "request-review"
            autoApprove = (toolPermission == "always-proceed")
        } else {
            toolPermission = if (autoApprove) "always-proceed" else "request-review"
        }
        agentMode = prefs.getString("agent_mode", "auto") ?: "auto"
        selectedAgent = prefs.getString("selected_agent", "") ?: ""
        projectId = prefs.getString("project_id", "") ?: ""
        remoteAgentEnabled = prefs.getBoolean("remote_agent_enabled", false)
        enableTerminalSandbox = prefs.getBoolean("enable_terminal_sandbox", false)
        allowNonWorkspaceAccess = prefs.getBoolean("allow_non_workspace_access", false)
        proxyUrl = prefs.getString("proxy_url", "") ?: ""
        orchestratorPlanner = prefs.getString("orchestrator_planner", "") ?: ""
        orchestratorExecutor = prefs.getString("orchestrator_executor", "") ?: ""
    }

fun AgySession.updateCliSettings(
        toolPermission: String = this.toolPermission,
        agentMode: String = this.agentMode,
        selectedAgent: String = this.selectedAgent,
        projectId: String = this.projectId,
        remoteAgentEnabled: Boolean = this.remoteAgentEnabled,
        enableTerminalSandbox: Boolean = this.enableTerminalSandbox,
        allowNonWorkspaceAccess: Boolean = this.allowNonWorkspaceAccess,
        proxyUrl: String = this.proxyUrl,
        orchestratorPlanner: String = this.orchestratorPlanner,
        orchestratorExecutor: String = this.orchestratorExecutor,
    ) {
        this.toolPermission = toolPermission
        this.agentMode = agentMode
        this.selectedAgent = selectedAgent.trim()
        this.projectId = projectId.trim()
        this.remoteAgentEnabled = remoteAgentEnabled
        this.enableTerminalSandbox = enableTerminalSandbox
        this.allowNonWorkspaceAccess = allowNonWorkspaceAccess
        this.proxyUrl = proxyUrl.trim()
        this.orchestratorPlanner = orchestratorPlanner.trim()
        this.orchestratorExecutor = orchestratorExecutor.trim()
        this.autoApprove = (toolPermission == "always-proceed")
        current()?.let { it.auto = this.autoApprove }

        context.getSharedPreferences("agy", 0).edit()
            .putString("tool_permission", this.toolPermission)
            .putString("agent_mode", this.agentMode)
            .putString("selected_agent", this.selectedAgent)
            .putString("project_id", this.projectId)
            .putBoolean("remote_agent_enabled", this.remoteAgentEnabled)
            .putBoolean("enable_terminal_sandbox", this.enableTerminalSandbox)
            .putBoolean("allow_non_workspace_access", this.allowNonWorkspaceAccess)
            .putString("proxy_url", this.proxyUrl)
            .putString("orchestrator_planner", this.orchestratorPlanner)
            .putString("orchestrator_executor", this.orchestratorExecutor)
            .apply()
        save()
        syncCliSettingsToDisk()
    }

internal fun AgySession.syncCliSettingsToDisk() {
        val disabled = context.getSharedPreferences("agy", 0)
            .getStringSet("disabled_skills", emptySet())?.toList().orEmpty()
        val tp = toolPermission
        val am = agentMode
        val ag = selectedAgent
        val pj = projectId
        val ra = remoteAgentEnabled
        val sandbox = enableTerminalSandbox
        val nonWs = allowNonWorkspaceAccess
        val planner = orchestratorPlanner
        val executor = orchestratorExecutor
        Thread {
            runCatching {
                val settingsPath = "$HOME_DIR/.gemini/antigravity-cli/settings.json"
                val existing = runCatching {
                    val p = execSu("cat ${shq(settingsPath)} 2>/dev/null")
                    p.inputStream.bufferedReader().readText().also { p.waitFor() }
                }.getOrDefault("")
                val root = runCatching {
                    if (existing.trim().startsWith("{")) JSONObject(existing) else JSONObject()
                }.getOrDefault(JSONObject())
                root.put("toolPermission", tp)
                root.put("agentMode", am)
                if (ag.isNotEmpty()) root.put("agent", ag) else root.remove("agent")
                if (pj.isNotEmpty()) root.put("project", pj) else root.remove("project")
                root.put("remoteAgent", ra)
                root.put("enableTerminalSandbox", sandbox)
                root.put("allowNonWorkspaceAccess", nonWs)
                if (planner.isNotEmpty() || executor.isNotEmpty()) {
                    val orch = root.optJSONObject("orchestrator") ?: JSONObject()
                    if (planner.isNotEmpty()) orch.put("planner", planner) else orch.remove("planner")
                    if (executor.isNotEmpty()) orch.put("executor", executor) else orch.remove("executor")
                    root.put("orchestrator", orch)
                }
                val disabledArr = JSONArray()
                disabled.sorted().forEach { disabledArr.put(it) }
                root.put("disabledSkills", disabledArr)

                val tmp = File(context.cacheDir, "agy-settings.json")
                tmp.writeText(root.toString(2))
                execSu(
                    "mkdir -p ${shq("$HOME_DIR/.gemini/antigravity-cli")} && " +
                        "cp ${shq(tmp.absolutePath)} ${shq(settingsPath)} && chmod 644 ${shq(settingsPath)}",
                ).waitFor()
            }
        }.start()
    }


    // ---------- 扩展 ----------

fun AgySession.refreshExtras() {
        Thread {
            val mcp = mcpList()
            val plugins = pluginList()
            val skills = scanSkills()
            main.post {
                mcpServers.clear()
                mcpServers.addAll(mcp)
                mcpCount = if (mcp.isEmpty()) "未配置" else mcp.size.toString() + " 个"
                pluginCount = if (plugins.isEmpty()) "未安装" else plugins.size.toString() + " 个"
                skillList = skills
            }
        }.start()
    }

internal fun AgySession.disabledSkillsDir(): File = File(context.filesDir, "skills-disabled")

internal fun AgySession.scanSkills(): List<Pair<String, Boolean>> {
        val builtinDir = "$HOME_DIR/.gemini/antigravity-cli/builtin/skills"
        val disabledDir = disabledSkillsDir().absolutePath
        val enabledOut = runCatching {
            val p = execSu("ls -1 ${shq(builtinDir)} 2>/dev/null")
            p.inputStream.bufferedReader().readText().also { p.waitFor() }
        }.getOrDefault("")
        val disabledOut = runCatching {
            val p = execSu("ls -1 ${shq(disabledDir)} 2>/dev/null")
            p.inputStream.bufferedReader().readText().also { p.waitFor() }
        }.getOrDefault("")
        val map = LinkedHashMap<String, Boolean>()
        disabledOut.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith(".") }
            .forEach { map[it] = false }
        enabledOut.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith(".") }
            .forEach { map[it] = true }
        return map.entries.sortedBy { it.key }.map { it.key to it.value }
    }

fun AgySession.toggleSkill(name: String) {
        val cleanName = name.trim()
        if (cleanName.isEmpty() || cleanName.contains('/') || cleanName.contains("..")) return
        val currentlyEnabled = skillList.firstOrNull { it.first == cleanName }?.second ?: true
        val builtinPath = "$HOME_DIR/.gemini/antigravity-cli/builtin/skills/$cleanName"
        val disabledDir = disabledSkillsDir().absolutePath
        val disabledPath = "$disabledDir/$cleanName"
        Thread {
            val cmd = if (currentlyEnabled) {
                "mkdir -p ${shq(disabledDir)} && mv ${shq(builtinPath)} ${shq(disabledPath)}"
            } else {
                "mkdir -p ${shq("$HOME_DIR/.gemini/antigravity-cli/builtin/skills")} && mv ${shq(disabledPath)} ${shq(builtinPath)}"
            }
            val moveCode = runCatching { execSu(cmd).waitFor() }.getOrDefault(-1)
            val refreshed = scanSkills()
            main.post {
                skillList = refreshed
                if (moveCode != 0) {
                    initLog = "技能 $cleanName 切换失败"
                    return@post
                }
                acpState = "重连中…"
                initLog = "技能 $cleanName 已切换，正在重连 ACP…"
            }
            if (moveCode != 0) return@Thread

            val oldClient = client
            val binDir = PhoneCtlInstaller.ensureInstalled(context)
            val bridgeEnv = PhoneBridgeServer.bridgeEnvPath.ifEmpty { File(context.filesDir, "bridge.env").absolutePath }
            val tmpDir = PhoneCtlInstaller.tmpDir(context)
            val acpCmd = "mkdir -p $HOME_DIR ${shq(tmpDir)}; " +
                proxyEnvPrefix() +
                "HOME=$HOME_DIR " +
                "AGY_BRIDGE_ENV=${shq(bridgeEnv)} " +
                "AGY_TMP_DIR=${shq(tmpDir)} " +
                "AGY_LAUNCH_MODE=${if (splitMode) "SPLIT" else "FULL"} " +
                "PATH=${shq(binDir)}:/system/bin:/system/xbin:/vendor/bin " +
                "exec $NATIVE acp"
            val nextClient = AcpClient(
                onServer = { onServerMessage(it) },
                onExit = { msg ->
                    if (msg.contains("keyringAuth: failed to load stored token")) {
                        Thread { repairTokenIfNeeded() }.start()
                    }
                    main.post { acpState = msg }
                },
            )
            val started = nextClient.start(acpCmd)
            if (!started) {
                main.post {
                    acpState = if (oldClient?.alive() == true) "已连接" else "未连接"
                    initLog = "重连失败，技能未生效"
                }
                return@Thread
            }
            val initParams = JSONObject()
                .put("protocolVersion", 1)
                .put("clientInfo", JSONObject().put("name", "agyapp").put("version", "1.0"))
            val prevClient = client
            client = nextClient
            val initResp = rpc("initialize", initParams, 15000)
            if (initResp == null || initResp.has("error")) {
                nextClient.stop()
                client = prevClient
                main.post {
                    acpState = if (prevClient?.alive() == true) "已连接" else "未连接"
                    initLog = "重连失败，技能未生效"
                }
                return@Thread
            }
            prevClient?.stop()
            acpSessions.clear()
            main.post {
                acpState = "已连接"
                initLog = "技能 $cleanName 已生效并重连"
            }
        }.start()
    }

fun AgySession.mcpList(): List<String> = runCli("mcp list")
        .lines().map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("No MCP") && !it.startsWith("ERROR") }
        // CLI 输出第一行是表头（NAME  TYPE  STATUS  COMMAND/URL），不是真实配置项
        .filterNot { it.startsWith("NAME") || it.contains("COMMAND/URL") }

fun AgySession.mcpAdd(name: String, url: String) {
        Thread { runCli("mcp add " + shq(name) + " " + shq(url)); main.post { initLog = "已添加 MCP：" + name } }.start()
    }

fun AgySession.mcpRemove(name: String) {
        Thread { runCli("mcp remove " + shq(name)); main.post { initLog = "已移除 MCP：" + name } }.start()
    }

fun AgySession.pluginList(): List<String> = runCli("plugin list")
        .lines().map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("No plugins") && !it.startsWith("ERROR") }

/**
 * 从本地 zip 装插件。
 *
 * 运行时**不接受 zip 路径**（会报 install target must be a directory），
 * 所以这里先解压到 cache 目录，再对它里面的 plugin.json 所在层执行 install。
 */
fun AgySession.installPluginZip(
        displayName: String,
        readBytes: () -> ByteArray,
        onResult: (String) -> Unit,
    ) {
        Thread {
            val msg = runCatching {
                val work = java.io.File(context.cacheDir, "plugin-local").apply {
                    deleteRecursively(); mkdirs()
                }
                val bytes = readBytes()
                val unpacked = java.io.File(work, "unpacked").apply { mkdirs() }
                java.util.zip.ZipInputStream(bytes.inputStream()).use { zis ->
                    var e = zis.nextEntry
                    while (e != null) {
                        val name = e.name.replace('\\', '/')
                        if (!name.startsWith("/") && !name.contains("..")) {
                            val out = java.io.File(unpacked, name)
                            if (e.isDirectory) out.mkdirs() else {
                                out.parentFile?.mkdirs()
                                out.outputStream().use { zis.copyTo(it) }
                            }
                        }
                        zis.closeEntry()
                        e = zis.nextEntry
                    }
                }
                fun findRoot(d: java.io.File, depth: Int = 0): java.io.File? {
                    if (depth > 3) return null
                    if (java.io.File(d, "plugin.json").isFile) return d
                    d.listFiles()?.filter { it.isDirectory }?.forEach { c ->
                        findRoot(c, depth + 1)?.let { return it }
                    }
                    return null
                }
                val root = findRoot(unpacked)
                    ?: return@runCatching "安装失败：压缩包里没有 plugin.json"
                val (code, out) = runCliWithCode("plugin install ${shq(root.absolutePath)}")
                val text = out.lines()
                    .filterNot { it.startsWith("ERROR: logging before google.Init") }
                    .filter { it.isNotBlank() }
                    .joinToString("\n").trim()
                work.deleteRecursively()
                if (code == 0) "安装成功：${displayName}" + if (text.isNotEmpty()) "\n$text" else ""
                else "安装失败：${text.ifBlank { "退出码 $code" }}"
            }.getOrElse { "安装失败：${it.message}" }
            runCatching { main.post { onResult(msg) } }
        }.apply { isDaemon = true }.start()
    }

fun AgySession.pluginAction(action: String, name: String): Pair<Boolean, String> {
        val clean = name.trim()
        if (clean.isEmpty()) return false to "插件名不能为空"
        val (code, out) = runCliWithCode("plugin $action ${shq(clean)}")
        val msg = out.lines()
            .filterNot { it.startsWith("ERROR: logging before google.Init") }
            .joinToString("\n")
            .trim()
        return (code == 0) to (if (code == 0) msg.ifBlank { "操作成功" } else msg.ifBlank { "退出码 $code" }.take(200))
    }

fun AgySession.agentsList(): List<Pair<String, String>> {
        val raw = runCli("agents")
        return raw.lines()
            .map { it.trim() }
            .filter {
                it.isNotEmpty() &&
                    !it.startsWith("ERROR:") &&
                    !it.startsWith("Available") &&
                    !it.startsWith("No agents")
            }
            .map { line ->
                val parts = line.split(Regex("\\s{2,}|\\s+-\\s+|:"), limit = 2)
                if (parts.size == 2) parts[0].trim() to parts[1].trim() else line to ""
            }
    }

fun AgySession.changelogText(): String {
        val (code, out) = runCliWithCode("changelog")
        val lines = out.lines()
            .filterNot { it.startsWith("ERROR: logging before google.Init") }
            .take(500)
        val text = lines.joinToString("\n").trim()
        return if (code == 0 && text.isNotEmpty()) text else "读取更新日志失败：${text.ifBlank { "退出码 $code" }.take(200)}"
    }

fun AgySession.runCliInstall(): Pair<Boolean, String> {
        val (code, out) = runCliWithCode("install")
        val text = out.lines()
            .filterNot { it.startsWith("ERROR: logging before google.Init") }
            .joinToString("\n")
            .trim()
        return (code == 0) to (text.ifBlank { if (code == 0) "初始化完成" else "退出码 $code" }.take(400))
    }

fun AgySession.refreshServerSessionCount() {
        Thread {
            val out = runCli("conversations list")
            val count = out.lines()
                .map { it.trim() }
                .count {
                    it.isNotEmpty() &&
                        !it.startsWith("ERROR:") &&
                        !it.startsWith("ID") &&
                        !it.startsWith("No ") &&
                        !it.startsWith("Total") &&
                        !it.startsWith("---")
                }
            main.post { serverSessionCount = count }
        }.start()
    }

    /** 服务端会话：调用 agy conversations clean 清理并刷新数量。 */
fun AgySession.cleanServerSessions() {
        Thread {
            val (code, out) = runCliWithCode("conversations clean")
            val msg = out.lines()
                .filterNot { it.startsWith("ERROR: logging before google.Init") }
                .joinToString(" ")
                .trim()
            main.post {
                initLog = if (code == 0) {
                    msg.ifBlank { "已清理服务端会话" }.take(120)
                } else {
                    "清理失败：${msg.ifBlank { "退出码 $code" }.take(120)}"
                }
            }
            refreshServerSessionCount()
        }.start()
    }

    /** 压缩当前会话上下文（ACP 的 /compact 斜杠命令）。 */
fun AgySession.compactCurrent() {
        val s = current() ?: return
        if (runs.containsKey(s.id)) return
        send("/compact")
    }

internal fun AgySession.runCliWithCode(args: String): Pair<Int, String> = runCatching {
        val p = execSu("${proxyEnvPrefix()}HOME=$HOME_DIR PATH=/system/bin exec $NATIVE " + args)
        val out = p.inputStream.bufferedReader().readText()
        val code = p.waitFor()
        code to out
    }.getOrElse { e -> -1 to (e.message ?: "执行异常") }

internal fun AgySession.runCli(args: String): String = runCliWithCode(args).second

