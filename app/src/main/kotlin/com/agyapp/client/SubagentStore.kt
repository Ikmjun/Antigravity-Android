package com.agyapp.client

import android.content.Context
import java.io.File

/**
 * 子代理定义（Antigravity CLI 的自定义子代理）。
 *
 * CLI 的 `agents` 子命令实测不输出任何内容（只打印一行初始化日志），
 * 而 CLI 自带的 customizations 文档/二进制字符串里写明子代理是 `agents/<name>.md`：
 * frontmatter 里写 name / description / subagent: true / mainAgent: false / tools，
 * 正文是 system prompt。
 *
 * 扫描位置（优先级从高到低）：
 *  1. `<workspace>/.agents/agents/<name>.md`、`<workspace>/.agents/<name>.md`（项目级）
 *  2. `<home>/.gemini/config/agents/<name>.md`（全局）
 *  3. `<home>/.gemini/antigravity-cli/agents/<name>.md`
 * 另外提供“从 Claude Code 的 ~/.claude/agents/<name>.md 导入”。
 */
data class SubagentDef(
    val name: String,
    val description: String,
    val tools: List<String> = emptyList(),
    val body: String = "",
    val path: String = "",
    val source: String = "",
)

internal object SubagentStore {

    private val KNOWN_TOOLS = listOf(
        "read_file", "write_file", "edit_file", "run_command", "search_web", "manage_task",
    )

    private fun shq(s: String) = "'" + s.replace("'", "'\\''") + "'"

    private fun exec(cmd: String): Pair<Int, String> = runCatching {
        val p = RuntimeEnv.exec(cmd)
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor() to out
    }.getOrDefault(-1 to "")

    /** 执行一条短命令并读 stdout；带 15 秒硬超时，避免 CLI 不退出把界面卡死。 */
    fun execWithTimeout(cmd: String, timeoutSec: Long = 15): Pair<Int, String> = runCatching {
        val p = RuntimeEnv.exec(cmd)
        val out = StringBuilder()
        val t = Thread {
            runCatching {
                p.inputStream.bufferedReader().use { r ->
                    while (true) {
                        val line = r.readLine() ?: break
                        out.append(line).append('\n')
                    }
                }
            }
        }.apply { isDaemon = true; start() }
        val done = p.waitFor(timeoutSec, java.util.concurrent.TimeUnit.SECONDS)
        if (!done) {
            runCatching { p.destroyForcibly() }
            t.interrupt()
            return (-9) to out.toString()
        }
        t.join(800)
        p.exitValue() to out.toString()
    }.getOrDefault(-1 to "")

    /** 扫描所有位置的子代理定义。 */
    fun list(ctx: Context, workspaceHost: String?): List<SubagentDef> {
        val home = RuntimeEnv.homeDir()
        val roots = buildList {
            workspaceHost?.takeIf { it.isNotBlank() }?.let {
                add(it)
                add("$it/.agents/agents")
            }
            add("$home/.gemini/config/agents")
            add("$home/.gemini/antigravity-cli/agents")
        }.distinct()

        val out = LinkedHashMap<String, SubagentDef>()
        roots.forEach { dir ->
            // 直接 ls 目录下的 *.md（含 agents/<name>/agent.md）
            val (_, listing) = exec("ls -1 ${shq(dir)} 2>/dev/null")
            listing.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { entry ->
                val path = if (entry.endsWith(".md")) "$dir/$entry" else "$dir/$entry/agent.md"
                val (_, txt) = exec("cat ${shq(path)} 2>/dev/null")
                if (txt.isBlank()) return@forEach
                val def = parse(txt, fallbackName = entry.removeSuffix(".md"), path = path, source = dir)
                if (def.name.isNotBlank() && def.name !in out) out[def.name] = def
            }
        }
        return out.values.toList()
    }

    fun parse(text: String, fallbackName: String = "", path: String = "", source: String = ""): SubagentDef {
        var name = fallbackName
        var desc = ""
        var tools: List<String> = emptyList()
        var body = text
        val fm = Regex("^---\\s*\\n(.*?)\\n---\\s*\\n?", RegexOption.DOT_MATCHES_ALL).find(text)
        if (fm != null) {
            val head = fm.groupValues[1]
            body = text.substring(fm.range.last + 1).trim()
            head.lines().forEach { line ->
                val t = line.trim()
                if (t.startsWith("name:")) name = t.removePrefix("name:").trim().trim('"', '\'')
                else if (t.startsWith("description:")) desc = t.removePrefix("description:").trim().trim('"', '\'')
                else if (t.startsWith("tools:")) {
                    val raw = t.removePrefix("tools:").trim().trim('[', ']')
                    tools = raw.split(",").map { it.trim().trim('"', '\'') }.filter { it.isNotEmpty() }
                }
            }
        }
        return SubagentDef(
            name = name.ifBlank { "未命名子代理" },
            description = desc,
            tools = tools,
            body = body,
            path = path,
            source = source,
        )
    }

    /** 生成 frontmatter + 正文。 */
    fun render(name: String, description: String, tools: List<String>, body: String): String = buildString {
        appendLine("---")
        appendLine("name: $name")
        appendLine("description: ${description.replace('\n', ' ').trim()}")
        appendLine("subagent: true")
        appendLine("mainAgent: false")
        appendLine("tools: [${tools.joinToString(", ")}]")
        appendLine("---")
        appendLine()
        append(body.trim())
        appendLine()
    }

    private fun agentsDir(): String = "${RuntimeEnv.homeDir()}/.gemini/config/agents"

    /** 新建/覆盖一个子代理到全局 agents 目录。返回是否成功。 */
    fun save(name: String, description: String, tools: List<String>, body: String): Boolean {
        val safe = name.trim().replace(Regex("[^A-Za-z0-9_.-\\u4e00-\\u9fa5]"), "-").ifBlank { "agent" }
        val dir = agentsDir()
        val content = render(safe, description, tools, body)
        val b64 = android.util.Base64.encodeToString(content.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP)
        val cmd = "mkdir -p ${shq(dir)} && echo ${shq(b64)} | base64 -d > ${shq("$dir/$safe.md")} && chmod 644 ${shq("$dir/$safe.md")}"
        val (c, _) = exec(cmd)
        return c == 0
    }

    fun delete(def: SubagentDef): Boolean {
        if (def.path.isBlank()) return false
        val (c, _) = exec("rm -f ${shq(def.path)}")
        return c == 0
    }

    /**
     * 把子代理定义与任务拼成一条可直接发送的 prompt。
     * 当前执行通道：在当前会话里用当前后端模型执行，回复作为会话的一条 Turn 回填。
     */
    fun dispatchPrompt(def: SubagentDef, task: String): String {
        val t = task.trim().ifBlank { "请按你的职责给出可直接使用的结论或结果。" }
        return buildString {
            append("[子代理任务] 由子代理「").append(def.name).append("」执行")
            if (def.description.isNotBlank()) append("（").append(def.description.trim()).append("）")
            append("\n\n[子代理提示词]\n")
            append(def.body.trim().ifBlank { def.description.trim().ifBlank { def.name } })
            append("\n\n[任务]\n")
            append(t)
        }
    }

    fun allTools(): List<String> = KNOWN_TOOLS

    /** 工具的中文说明：列表里显示中文，写入 frontmatter 时用英文 ID。 */
    fun toolLabel(id: String): String = when (id) {
        "read_file" -> "读取文件"
        "write_file" -> "写入文件"
        "edit_file" -> "编辑文件"
        "run_command" -> "执行命令"
        "search_web" -> "联网搜索"
        "manage_task" -> "任务管理"
        else -> id
    }

    fun toolSummary(id: String): String = when (id) {
        "read_file" -> "查看文件内容、搜索文件"
        "write_file" -> "新建或覆盖文件"
        "edit_file" -> "修改文件内容"
        "run_command" -> "执行终端命令"
        "search_web" -> "联网搜索与网页抓取"
        "manage_task" -> "创建/更新任务清单"
        else -> id
    }

    /** 列出可导入的 Claude Code 子代理（~/.claude/agents/<name>.md）。 */
    fun importableFromClaude(): List<SubagentDef> {
        val dirs = listOf(
            "${RuntimeEnv.homeDir()}/.claude/agents",
            "/data/user/0/com.agyapp.client/files/claude/agents",
        )
        val out = ArrayList<SubagentDef>()
        dirs.forEach { dir ->
            val (_, listing) = exec("ls -1 ${shq(dir)} 2>/dev/null")
            listing.lines().map { it.trim() }.filter { it.endsWith(".md") }.forEach { f ->
                val path = "$dir/$f"
                val (_, txt) = exec("cat ${shq(path)} 2>/dev/null")
                if (txt.isNotBlank()) out.add(parse(txt, fallbackName = f.removeSuffix(".md"), path = path, source = dir))
            }
        }
        return out
    }

    /** 把 Claude Code 的 Read/Edit/Bash 等工具名映射到 CLI 原生工具名。 */
    fun mapClaudeTools(tools: List<String>): List<String> {
        val map = mapOf(
            "read" to "read_file", "glob" to "read_file", "grep" to "read_file",
            "edit" to "edit_file", "multiedit" to "edit_file", "write" to "write_file",
            "bash" to "run_command", "websearch" to "search_web", "webfetch" to "search_web",
            "task" to "manage_task",
        )
        val out = tools.mapNotNull { t -> map[t.lowercase()].takeIf { it != null } }.distinct().toMutableList()
        if (out.isEmpty()) out.addAll(KNOWN_TOOLS)
        return out
    }
}
