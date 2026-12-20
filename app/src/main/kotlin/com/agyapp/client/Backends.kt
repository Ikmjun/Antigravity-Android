package com.agyapp.client

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * AI 后端描述：agyapp 走的是 ACP（Agent Client Protocol，JSON-RPC over stdio）。
 * agy 只是其中一个后端；任何说 ACP 的 CLI（Codex、Claude Code、Gemini CLI、OpenCode …）
 * 只要在手机上能跑起来，都可以用同一套客户端链路接入。
 *
 * 参考 dsh-go（ccch1mneyyy/dsh-go）的 ACP_PRESETS 与 custom-acp 设计：
 *  - 每个后端 = 一条可执行命令 + 参数 + 独立 HOME；
 *  - 能力位决定 UI/协议里哪些动作可用（模型表、MCP、系统提示 …）；
 *  - 自定义 ACP 后端存在 prefs 里，可增删。
 *
 * 运行环境（runner）：
 *  - host：直接以 root 在 Android 上执行（agy 原生二进制走这条）；
 *  - linux：套在 Eta 的 Debian(Linux) chroot 里执行（node/npm 装的 ACP 适配器走这条），
 *    由 [ensureLinuxRunner] 生成的 linux-acp-run 脚本负责挂载 + chroot + 注入 HOME/PATH。
 */
data class BackendSpec(
    val id: String,
    val label: String,
    val command: String,
    val args: List<String>,
    val capabilities: Set<String>,
    val hint: String = "",
    val builtin: Boolean = true,
    /** true = 在 Linux chroot（Debian）里运行 command；false = 直接在 Android 上运行。 */
    val viaLinux: Boolean = false,
    val npmPackages: String? = null,
) {
    fun cap(name: String): Boolean = name in capabilities
}

object Backends {
    const val CAP_SYSTEM_PROMPT = "systemPrompt"
    const val CAP_MODELS = "models"
    const val CAP_MCP = "mcp"
    const val DEFAULT_ID = "agy"

    private const val PREFS = "agy"
    private const val KEY_ACTIVE = "backend_id"
    private const val KEY_CUSTOM = "backends_custom"

    private val AGY_CAPS = setOf(CAP_SYSTEM_PROMPT, CAP_MODELS, CAP_MCP)

    fun agySpec(): BackendSpec = BackendSpec(
        id = DEFAULT_ID,
        label = "Antigravity CLI",
        command = RuntimeEnv.nativeBin(),
        args = listOf("acp"),
        capabilities = AGY_CAPS,
        hint = "内置运行时，在账号页登录后即可使用。",
    )

    /** ACP 预设（对齐 dsh-go 的 ACP_PRESETS：agy / opencode / gemini / qwen / pi，另加 codex / claude 适配器）。 */
    private val ACP_PRESETS = listOf(
        BackendSpec(
            "codex", "Codex（codex-acp）", "codex-acp", emptyList(), setOf(CAP_MODELS),
            "在 Linux 环境安装：npm i -g @agentclientprotocol/codex-acp",
            viaLinux = true, npmPackages = "@agentclientprotocol/codex-acp",
        ),
        BackendSpec(
            "claude", "Claude Code（claude-code-acp）", "claude-code-acp", emptyList(), setOf(CAP_MODELS),
            "在 Linux 环境安装：npm i -g @zed-industries/claude-code-acp",
            viaLinux = true, npmPackages = "@zed-industries/claude-code-acp",
        ),
        BackendSpec(
            "gemini", "Gemini CLI", "gemini", listOf("--experimental-acp"), setOf(CAP_MODELS),
            "在 Linux 环境安装：npm i -g @google/gemini-cli",
            viaLinux = true, npmPackages = "@google/gemini-cli",
        ),
        BackendSpec(
            "opencode", "OpenCode", "opencode", listOf("acp"), setOf(CAP_MODELS),
            "在 Linux 环境安装：npm i -g opencode-ai",
            viaLinux = true, npmPackages = "opencode-ai",
        ),
        BackendSpec(
            "qwen", "Qwen Code", "qwen", listOf("--experimental-acp"), setOf(CAP_MODELS),
            "在 Linux 环境安装：npm i -g @qwen-code/qwen-code",
            viaLinux = true, npmPackages = "@qwen-code/qwen-code",
        ),
        BackendSpec(
            "pi", "Pi", "pi-acp", emptyList(), setOf(CAP_MODELS),
            "在 Linux 环境安装：npm i -g @earendil-works/pi-coding-agent pi-acp",
            viaLinux = true, npmPackages = "@earendil-works/pi-coding-agent pi-acp",
        ),
    )

    fun builtinSpecs(): List<BackendSpec> = listOf(agySpec()) + ACP_PRESETS

    fun customSpecs(ctx: Context): List<BackendSpec> {
        val raw = ctx.getSharedPreferences(PREFS, 0).getString(KEY_CUSTOM, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    val label = o.optString("label")
                    val cmd = o.optString("command")
                    if (id.isBlank() || label.isBlank() || cmd.isBlank()) continue
                    val args = o.optJSONArray("args")?.let { a -> (0 until a.length()).map { a.optString(it) } }
                        ?: emptyList()
                    add(
                        BackendSpec(
                            id, label, cmd, args, setOf(CAP_MODELS), "", builtin = false,
                            viaLinux = o.optBoolean("viaLinux", false),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveCustomSpecs(ctx: Context, specs: List<BackendSpec>) {
        val arr = JSONArray()
        specs.filter { !it.builtin }.forEach { sp ->
            arr.put(
                JSONObject()
                    .put("id", sp.id)
                    .put("label", sp.label)
                    .put("command", sp.command)
                    .put("args", JSONArray(sp.args))
                    .put("viaLinux", sp.viaLinux),
            )
        }
        ctx.getSharedPreferences(PREFS, 0).edit().putString(KEY_CUSTOM, arr.toString()).apply()
    }

    fun addCustomSpec(
        ctx: Context,
        label: String,
        command: String,
        args: List<String>,
        viaLinux: Boolean = false,
    ): BackendSpec? {
        val l = label.trim()
        val c = command.trim()
        if (l.isEmpty() || c.isEmpty()) return null
        val id = "custom-" + Integer.toHexString((l + c).hashCode()) + "-" + System.currentTimeMillis().toString(36)
        val spec = BackendSpec(id, l, c, args, setOf(CAP_MODELS), "", builtin = false, viaLinux = viaLinux)
        saveCustomSpecs(ctx, customSpecs(ctx) + spec)
        return spec
    }

    fun removeCustomSpec(ctx: Context, id: String) {
        saveCustomSpecs(ctx, customSpecs(ctx).filterNot { it.id == id })
        if (activeId(ctx) == id) setActive(ctx, DEFAULT_ID)
    }

    fun allSpecs(ctx: Context): List<BackendSpec> = builtinSpecs() + customSpecs(ctx)

    fun activeId(ctx: Context): String {
        val id = ctx.getSharedPreferences(PREFS, 0).getString(KEY_ACTIVE, DEFAULT_ID) ?: DEFAULT_ID
        return if (allSpecs(ctx).any { it.id == id }) id else DEFAULT_ID
    }

    fun setActive(ctx: Context, id: String) {
        ctx.getSharedPreferences(PREFS, 0).edit().putString(KEY_ACTIVE, id).apply()
    }

    fun active(ctx: Context): BackendSpec =
        allSpecs(ctx).firstOrNull { it.id == activeId(ctx) } ?: agySpec()

    /**
     * 每个后端一个独立 HOME：
     *  - agy 沿用原来的 Android home 目录（登录态不变）；
     *  - host 运行的其它后端：/data/local/tmp/agy/backends/<id>/home；
     *  - linux 运行的后端：chroot 内 /root/.agyapp-backends/<id>（返回这个 chroot 路径）。
     */
    fun homeDir(spec: BackendSpec): String {
        if (spec.id == DEFAULT_ID) return RuntimeEnv.homeDir()
        if (spec.viaLinux) return "/root/.agyapp-backends/${spec.id}"
        return File(RuntimeEnv.agyRoot(), "backends/${spec.id}/home").absolutePath
    }

    // ---------- Linux 环境执行器 ----------

    private const val LINUX_RUNNER_MARK = "# agyapp linux-acp-run v5"

    /**
     * Linux 环境执行器：只在 agy 自己的独立 Linux 环境（Ubuntu 24.04 ARM64，
     * /data/local/tmp/agy/linux/rootfs，设置 → Linux 独立环境）里运行，不依赖任何外部 App 的环境。
     * 用法: linux-acp-run <homeKey> <command> [args...]
     *  - homeKey：每个后端独立的 HOME=/root/.agyapp-backends/<homeKey>（登录态互相隔离）；
     *  - 挂载 dev/devpts/proc/sys/workspace/sdcard（与 agy-linux-inner.sh 一致）；
     *  - 若 rootfs 不存在则直接报错退出（127）。
     */
    private fun runnerScript(): String = """#!/system/bin/sh
$LINUX_RUNNER_MARK
# su 起的外层 shell 环境极简（PATH 可能为空），这里显式给 PATH 并使用绝对路径。
PATH=/system/bin:/system/xbin:/vendor/bin
export PATH
if [ "${'$'}1" != "--ns" ]; then
  exec /system/bin/nsenter -t 1 -m -- /system/bin/sh "${'$'}0" --ns "${'$'}@"
fi
shift
H="${'$'}1"; shift
R=/data/local/tmp/agy/linux/rootfs
if [ ! -x "${'$'}R/usr/bin/env" ]; then
  echo "agy Linux 独立环境未安装：${'$'}R/usr/bin/env 不存在" >&2
  exit 127
fi
isMounted() { grep -q " ${'$'}1 " /proc/mounts; }
mkdir -p "${'$'}R/dev" "${'$'}R/dev/pts" "${'$'}R/proc" "${'$'}R/sys" "${'$'}R/workspace" "${'$'}R/sdcard" "${'$'}R/root/.agyapp-backends/${'$'}H"
isMounted "${'$'}R/dev"     || mount --bind /dev "${'$'}R/dev" 2>/dev/null
isMounted "${'$'}R/dev/pts" || mount -t devpts devpts "${'$'}R/dev/pts" 2>/dev/null
isMounted "${'$'}R/proc"    || mount -t proc proc "${'$'}R/proc" 2>/dev/null
# 旧会话留下的 proc 挂载可能属于别的 pid 命名空间（目录空、/proc/self/exe 不可用），
# codex 等工具依赖它定位自身可执行文件，这里发现不可用就再叠挂一层新的 proc。
[ -e "${'$'}R/proc/self/status" ] || mount -t proc proc "${'$'}R/proc" 2>/dev/null
isMounted "${'$'}R/sys"     || mount -t sysfs sysfs "${'$'}R/sys" 2>/dev/null
isMounted "${'$'}R/workspace" || mount --bind /data/local/tmp/agy/linux/workspace "${'$'}R/workspace" 2>/dev/null
isMounted "${'$'}R/sdcard"  || mount --bind /storage/emulated/0 "${'$'}R/sdcard" 2>/dev/null
exec chroot "${'$'}R" /usr/bin/env -i HOME="/root/.agyapp-backends/${'$'}H" TERM=xterm-256color LANG=C.UTF-8 DEBIAN_FRONTEND=noninteractive PATH="/root/.agyapp-backends/${'$'}H/.local/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin" "${'$'}@"
"""

    /** 写/更新 linux-acp-run 脚本到 app 私有目录，返回脚本路径。 */
    fun ensureLinuxRunner(ctx: Context): String {
        val dir = File(ctx.filesDir, "backends").apply { mkdirs() }
        val f = File(dir, "linux-acp-run")
        val text = runnerScript()
        if (!f.isFile || runCatching { f.readText() }.getOrNull() != text) {
            f.writeText(text)
        }
        runCatching { f.setExecutable(true, false) }
        return f.absolutePath
    }

    /**
     * 组装最终可执行的命令字符串（含引号转义），供 AcpConnector 启动 ACP 进程：
     *  - host：`exec <command> <args...>`
     *  - linux：`exec /system/bin/sh <runner> <id> <command> <args...>`（runner 自己 nsenter + chroot）
     */
    fun launchCommand(ctx: Context, spec: BackendSpec): String {
        if (!spec.viaLinux) {
            val args = spec.args.joinToString(" ") { shq(it) }
            return "exec ${shq(spec.command)}" + (if (args.isNotEmpty()) " $args" else "")
        }
        val runner = ensureLinuxRunner(ctx)
        val command = if (spec.id == "claude" && spec.builtin) {
            listOf("sh", "-c", """
                key="${'$'}HOME/.agyapp-api-key"
                if [ -s "${'$'}key" ]; then
                    ANTHROPIC_API_KEY=$(cat "${'$'}key") || exit 1
                    export ANTHROPIC_API_KEY
                fi
                exec claude-code-acp
            """.trimIndent())
        } else listOf(spec.command) + spec.args
        val parts = (listOf("/system/bin/sh", runner, spec.id) + command)
            .joinToString(" ") { shq(it) }
        return "exec $parts"
    }

    /** 命令是否真的能跑：绝对路径看可执行位；裸命令名用 sh -c command -v 查 PATH（linux 后端在 chroot 里查）。 */
    fun probe(ctx: Context, spec: BackendSpec): Boolean {
        if (spec.viaLinux) {
            val runner = ensureLinuxRunner(ctx)
            val shCmd = "command -v " + spec.command + " 2>/dev/null"
            val p = runCatching {
                RuntimeEnv.exec("/system/bin/sh ${shq(runner)} ${shq(spec.id)} sh -c ${shq(shCmd)}")
            }.getOrNull() ?: return false
            val out = runCatching { p.inputStream.bufferedReader().readText().trim() }.getOrDefault("")
            runCatching { p.waitFor() }
            return out.lineSequence().any { it.trim().startsWith("/") }
        }
        if (spec.command.startsWith("/")) return runCatching { File(spec.command).canExecute() }.getOrDefault(false)
        val home = homeDir(spec)
        val path = pathFor(home)
        val p = runCatching { RuntimeEnv.exec("PATH=${shq(path)} command -v ${shq(spec.command)} 2>/dev/null") }
            .getOrNull() ?: return false
        val out = runCatching { p.inputStream.bufferedReader().readText().trim() }.getOrDefault("")
        runCatching { p.waitFor() }
        return out.startsWith("/")
    }

    /** host 后端的 PATH：先各后端 HOME 下的本地 bin（npm -g 常见落点），再内置运行时目录，最后系统目录。 */
    fun pathFor(home: String, binDir: String = ""): String = buildString {
        if (binDir.isNotEmpty()) append(binDir).append(':')
        append(home).append("/.local/bin:")
        append(home).append("/.npm-global/bin:")
        append(home).append("/.npm/bin:")
        append("/data/local/tmp/agy/bin:")
        append("/system/bin:/system/xbin:/vendor/bin")
    }

    /** 安装内置预设指定的全局 npm 包。 */
    fun linuxNpmInstall(pkg: String, backendId: String = "installer", onDone: (Boolean, String) -> Unit = { _, _ -> }) {
        Thread {
            val r = runCatching {
                val runner = runCatching {
                    // 引导页使用 installer，后端页使用对应的独立 HOME。
                    val ctx = AppCtx.get()
                    if (ctx != null) ensureLinuxRunner(ctx) else ""
                }.getOrDefault("")
                val packages = pkg.split(" ").joinToString(" ") { shq(it) }
                val inner = if (backendId == "qwen" || backendId == "pi") {
                    // runner 已将 HOME/.local/bin 放在 PATH 首位，不影响全局 Node。
                    """
                        set -e
                        export npm_config_prefix="${'$'}HOME/.local"
                        if ! node -e 'const [m,n]=process.versions.node.split(".").map(Number); process.exit(m>22 || (m===22 && n>=19) ? 0 : 1)'; then
                            npm i -g --no-audit --no-fund node@22
                            hash -r
                        fi
                        npm i -g --no-audit --no-fund $packages
                    """.trimIndent()
                } else "npm i -g --no-audit --no-fund $packages"
                val cmd = if (runner.isNotEmpty()) {
                    "/system/bin/sh " + shq(runner) + " " + shq(backendId) + " sh -c " + shq(inner)
                } else {
                    check(backendId == "installer") { "无法启动 Linux 环境" }
                    "/data/local/tmp/agy/agy-linux.sh /bin/sh -c " + shq(inner)
                }
                val p = RuntimeEnv.exec(cmd)
                val out = p.inputStream.bufferedReader().readText().also { p.waitFor() }
                (p.exitValue() == 0) to out.takeLast(600)
            }.getOrElse { false to (it.message ?: "安装失败") }
            onDone(r.first, r.second)
        }.start()
    }

    // ---------- 登录（Codex OAuth：codex login 启动本地 1455 回调服务器并打印登录链接） ----------

    /** 该后端是否支持在应用内一键登录。 */
    fun supportsLogin(spec: BackendSpec): Boolean = spec.builtin && spec.viaLinux && spec.id in setOf("codex", "claude")

    // 由 runner 在独立 HOME 内检查，应用 UID 无法直接读取 root 目录。
    fun isLoggedIn(ctx: Context, spec: BackendSpec): Boolean {
        if (!supportsLogin(spec)) return false
        val check = if (spec.id == "claude") {
            "sh -c " + shq("""test -s "${'$'}HOME/.agyapp-api-key" || test -s "${'$'}HOME/.claude/.credentials.json" """)
        } else "codex login status"
        return runCatching {
            val p = RuntimeEnv.exec("/system/bin/sh ${shq(ensureLinuxRunner(ctx))} ${shq(spec.id)} $check >/dev/null 2>&1")
            p.waitFor() == 0
        }.getOrDefault(false)
    }

    fun saveKey(ctx: Context, spec: BackendSpec, key: String): Boolean {
        require(supportsLogin(spec) && key.isNotBlank() && key.none { it.isWhitespace() })
        val cmd = if (spec.id == "claude") {
            "sh -c " + shq("""
                set -eu
                umask 077
                cd "${'$'}HOME"
                tmp=$(mktemp .agyapp-key.XXXXXX)
                trap 'rm -f "${'$'}tmp"' EXIT
                cat > "${'$'}tmp"
                test -s "${'$'}tmp"
                mv -fT "${'$'}tmp" .agyapp-api-key
            """.trimIndent())
        } else "codex login --with-api-key"
        val p = RuntimeEnv.exec("/system/bin/sh ${shq(ensureLinuxRunner(ctx))} ${shq(spec.id)} $cmd >/dev/null 2>&1")
        return try {
            p.outputStream.bufferedWriter().use { it.write(key) }
            p.waitFor() == 0
        } finally {
            p.destroy()
        }
    }

    @Volatile private var loginProc: Process? = null

    /** 结束当前登录进程（关闭弹窗时调用）。 */
    fun stopLogin() {
        runCatching { loginProc?.destroy() }
        loginProc = null
        // 用 [c]odex 写法避免 pkill 自身的 sh 命令行被同一模式匹配到
        runCatching { RuntimeEnv.exec("pkill -9 -f '[c]odex login' 2>/dev/null").waitFor() }
    }

    /** 启动后端登录进程（在 agy 独立 Linux 环境里跑 `<cmd> login`），输出行回调给 UI。 */
    fun startLogin(
        ctx: Context,
        spec: BackendSpec,
        onLine: (String) -> Unit,
        onExit: (Int) -> Unit,
    ): Process? {
        val runner = runCatching { ensureLinuxRunner(ctx) }.getOrNull() ?: return null
        val inner = when (spec.id) {
            "codex" -> listOf("codex", "login")
            else -> return null
        }
        val cmd = "/system/bin/sh " + shq(runner) + " " + shq(spec.id) + " " + inner.joinToString(" ") { shq(it) }
        return runCatching {
            val p = RuntimeEnv.exec(cmd)
            loginProc = p
            Thread {
                runCatching {
                    p.inputStream.bufferedReader().forEachLine { onLine(it) }
                }
                val code = runCatching { p.waitFor() }.getOrDefault(-1)
                onExit(code)
            }.start()
            p
        }.getOrNull()
    }

    private fun shq(x: String) = "'" + x.replace("'", "'\\''") + "'"
}
