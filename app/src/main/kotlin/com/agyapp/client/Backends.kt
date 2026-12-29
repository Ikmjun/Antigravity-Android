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

/**
 * 一个「凭据输入框」= 后端 HOME 里 `.agyapp-env` 的一行 KEY=VALUE。
 * 启动 ACP 前 runner 会 `set -a; . .agyapp-env; set +a`，所以环境变量型的 CLI（Gemini / Qwen / Pi / OpenCode）
 * 不用逐个实现登录协议，填上对应变量的值即可。
 */
data class KeyField(
    val env: String,
    val label: String,
    val placeholder: String = "",
    val optional: Boolean = false,
    val linkUrl: String = "",
)

/** 自定义 OpenAI 兼容后端（直接 HTTP 调 /chat/completions，不走 ACP）。 */
data class OpenAiConfig(
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = "",
    val protocol: ProviderProtocol = ProviderProtocol.OpenAiChat,
    val systemPrompt: String = "",
    val temperature: Double = -1.0,
    val maxTokens: Int = 0,
) {
    val configured: Boolean get() = baseUrl.isNotBlank() && apiKey.isNotBlank() && model.isNotBlank()
}

object Backends {
    const val CAP_SYSTEM_PROMPT = "systemPrompt"
    const val CAP_MODELS = "models"
    const val CAP_MCP = "mcp"
    const val DEFAULT_ID = "agy"
    const val OPENAI_ID = "openai-compat"

    private const val PREFS = "agy"
    private const val KEY_ACTIVE = "backend_id"
    private const val KEY_CUSTOM = "backends_custom"
    private const val KEY_OPENAI_BASE_URL = "openai_base_url"
    private const val KEY_OPENAI_API_KEY = "openai_api_key"
    private const val KEY_OPENAI_MODEL = "openai_model"
    private const val KEY_OPENAI_PROTOCOL = "openai_protocol"
    private const val KEY_OPENAI_SYSTEM_PROMPT = "openai_system_prompt"
    private const val KEY_OPENAI_TEMPERATURE = "openai_temperature"
    private const val KEY_OPENAI_MAX_TOKENS = "openai_max_tokens"

    fun openAiConfig(ctx: Context): OpenAiConfig {
        ProviderStore.migrateLegacyIfNeeded(ctx)
        val sp = ctx.getSharedPreferences(PREFS, 0)
        val systemPrompt = sp.getString(KEY_OPENAI_SYSTEM_PROMPT, null).orEmpty()
        val temperature = sp.getFloat(KEY_OPENAI_TEMPERATURE, -1.0f).toDouble()
        val maxTokens = sp.getInt(KEY_OPENAI_MAX_TOKENS, 0)
        val provider = ProviderStore.storedActiveProvider(ctx)
        if (provider != null) {
            return OpenAiConfig(
                baseUrl = provider.baseUrl,
                apiKey = ProviderStore.apiKey(ctx, provider.id),
                model = ProviderStore.chosenModel(ctx, provider.id),
                protocol = provider.protocol,
                systemPrompt = systemPrompt,
                temperature = temperature,
                maxTokens = maxTokens,
            )
        }
        return OpenAiConfig(
            baseUrl = sp.getString(KEY_OPENAI_BASE_URL, null).orEmpty(),
            apiKey = SecretStore.decrypt(ctx, sp.getString(KEY_OPENAI_API_KEY, null).orEmpty()),
            model = sp.getString(KEY_OPENAI_MODEL, null).orEmpty(),
            protocol = runCatching { ProviderProtocol.valueOf(sp.getString(KEY_OPENAI_PROTOCOL, null).orEmpty()) }
                .getOrDefault(ProviderProtocol.OpenAiChat),
            systemPrompt = systemPrompt,
            temperature = temperature,
            maxTokens = maxTokens,
        )
    }

    fun saveOpenAiConfig(ctx: Context, c: OpenAiConfig) {
        val encKey = if (c.apiKey.isEmpty()) "" else SecretStore.encrypt(ctx, c.apiKey)
        ctx.getSharedPreferences(PREFS, 0).edit()
            .putString(KEY_OPENAI_BASE_URL, c.baseUrl)
            .putString(KEY_OPENAI_API_KEY, encKey)
            .putString(KEY_OPENAI_MODEL, c.model)
            .putString(KEY_OPENAI_PROTOCOL, c.protocol.name)
            .putString(KEY_OPENAI_SYSTEM_PROMPT, c.systemPrompt)
            .putFloat(KEY_OPENAI_TEMPERATURE, c.temperature.toFloat())
            .putInt(KEY_OPENAI_MAX_TOKENS, c.maxTokens)
            .apply()
    }

    /** 执行一条短命令并读 stdout；带硬超时，避免 CLI 不退出把界面卡死。 */
    private fun execShellWithTimeout(cmd: String, timeoutSec: Long = 15): Pair<Int, String> = runCatching {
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

    private fun linuxExec(ctx: Context, cmd: String, timeoutSec: Long = 30): String {
        val runner = runCatching { ensureLinuxRunner(ctx) }.getOrDefault("")
        val full = if (runner.isNotEmpty()) {
            "/system/bin/sh " + shq(runner) + " " + shq("installer") + " sh -c " + shq(cmd)
        } else {
            "/data/local/tmp/agy/agy-linux.sh /bin/sh -c " + shq(cmd)
        }
        val (_, out) = execShellWithTimeout(full, timeoutSec)
        return out.trim()
    }

    /** npm 上该包的最新版本号；失败返回空串。 */
    fun linuxNpmLatest(ctx: Context, pkg: String): String {
        val first = pkg.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
        if (first.isEmpty()) return ""
        val out = linuxExec(ctx, "npm view " + shq(first) + " version 2>/dev/null")
        return out.lines().map { it.trim() }.lastOrNull { it.isNotEmpty() && !it.startsWith("npm") }.orEmpty()
    }

    /** 本地已安装的全局 npm 包版本号；失败返回空串。 */
    fun linuxNpmInstalled(ctx: Context, pkg: String): String {
        val first = pkg.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
        if (first.isEmpty()) return ""
        val script = """for d in "${'$'}HOME/.local/lib/node_modules" "${'$'}HOME/.npm-global/lib/node_modules" "${'$'}HOME/.npm/lib/node_modules"; do f="${'$'}d/$first/package.json"; if [ -f "${'$'}f" ]; then sed -n 's/.*"version"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' "${'$'}f" | head -1; break; fi; done"""
        val out = linuxExec(ctx, script, 15)
        return out.lines().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
    }

    fun openAiSpec(): BackendSpec = BackendSpec(
        id = OPENAI_ID,
        label = "OpenAI 兼容",
        command = "",
        args = emptyList(),
        capabilities = setOf(CAP_MODELS),
        hint = "直接调用模型提供商接口，支持 Chat / Responses / Messages / Gemini 协议。",
    )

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
            "codex", "Codex", "codex-acp", emptyList(), setOf(CAP_MODELS),
            "在 Linux 环境安装：npm i -g @agentclientprotocol/codex-acp",
            viaLinux = true, npmPackages = "@agentclientprotocol/codex-acp",
        ),
        BackendSpec(
            "claude", "Claude Code", "claude-code-acp", emptyList(), setOf(CAP_MODELS),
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
            "qwen", "Qwen Code", "qwen", listOf("--acp"), setOf(CAP_MODELS),
            "在 Linux 环境安装：npm i -g @qwen-code/qwen-code",
            viaLinux = true, npmPackages = "@qwen-code/qwen-code",
        ),
        BackendSpec(
            "pi", "Pi", "pi-acp", emptyList(), setOf(CAP_MODELS),
            "在 Linux 环境安装：npm i -g @earendil-works/pi-coding-agent pi-acp",
            viaLinux = true, npmPackages = "@earendil-works/pi-coding-agent pi-acp",
        ),
    )

    fun builtinSpecs(): List<BackendSpec> = listOf(agySpec(), openAiSpec()) + ACP_PRESETS

    internal fun isValidBackendId(id: String): Boolean =
        id.isNotBlank() && !id.contains("..") && Regex("^[A-Za-z0-9._-]+$").matches(id)

    internal fun isValidBackendCommand(cmd: String): Boolean =
        cmd.isNotBlank() && cmd.all { it.isLetterOrDigit() || it == '/' || it == '.' || it == '_' || it == '-' }

    private val ENV_VALUE_RE = Regex("^[A-Za-z0-9_\\-.:/=]*$")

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
                    if (!isValidBackendId(id) || label.isBlank() || !isValidBackendCommand(cmd)) continue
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
        if (!isValidBackendId(spec.id)) {
            return File(RuntimeEnv.agyRoot(), "backends/invalid/home").absolutePath
        }
        if (spec.viaLinux) return "/root/.agyapp-backends/${spec.id}"
        val root = runCatching { File(RuntimeEnv.agyRoot(), "backends").canonicalFile }.getOrNull()
            ?: File(RuntimeEnv.agyRoot(), "backends")
        val dir = File(root, "${spec.id}/home")
        val canonical = runCatching { dir.canonicalFile }.getOrNull()
            ?: return File(root, "invalid").absolutePath
        val rootPath = root.path
        return if (canonical.path == rootPath || canonical.path.startsWith(rootPath + File.separator)) {
            canonical.path
        } else {
            File(root, "invalid").absolutePath
        }
    }

    // ---------- Linux 环境执行器 ----------

    private const val LINUX_RUNNER_MARK = "# agyapp linux-acp-run v7"

    /**
     * Linux 环境执行器：只在 agy 自己的独立 Linux 环境（Ubuntu 24.04 ARM64，
     * /data/local/tmp/agy/linux/rootfs，设置 → Linux 独立环境）里运行，不依赖任何外部 App 的环境。
     * 用法: linux-acp-run <homeKey> <command> [args...]
     *  - homeKey：每个后端独立的 HOME=/root/.agyapp-backends/<homeKey>（登录态互相隔离）；
     *  - 挂载 dev/devpts/proc/sys/workspace/sdcard；另外把宿主 /system、/apex、/linkerconfig、/vendor
     *    挂进 chroot：chroot 里也能跑 am / input / dumpsys / wm / getprop / screencap（phone-ctl 依赖它们）；
     *  - 把 App 私有目录挂到 /usr/local/lib/agyapp/host，并在 /usr/local/bin 生成 phone-ctl 包装脚本，
     *    这样所有 Linux 后端（Codex / Claude / Gemini …）都能像 agy 一样调用 phone-ctl 控屏、开虚拟屏；
     *  - 若 rootfs 不存在则直接报错退出（127）。
    */
    private fun runnerScript(filesDir: String): String = """#!/system/bin/sh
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
mkdir -p "${'$'}R/dev" "${'$'}R/dev/pts" "${'$'}R/proc" "${'$'}R/sys" "${'$'}R/workspace" "${'$'}R/sdcard" "${'$'}R/data" "${'$'}R/system" "${'$'}R/apex" "${'$'}R/linkerconfig" "${'$'}R/vendor" "${'$'}R/system_ext" "${'$'}R/product" "${'$'}R/usr/local/lib/agyapp" "${'$'}R/usr/local/lib/agyapp/host" "${'$'}R/usr/local/bin" "${'$'}R/root/.agyapp-backends/${'$'}H" "${'$'}R/tmp/agyapp"
isMounted "${'$'}R/dev"     || mount --bind /dev "${'$'}R/dev" 2>/dev/null
# 旧版只用 --bind /dev，带不进 /dev/binderfs，chroot 里的 am/input/dumpsys 连不上系统服务；缺 binderfs 就换 --rbind 重挂。
[ -e "${'$'}R/dev/binderfs/binder" ] || mount --rbind /dev "${'$'}R/dev" 2>/dev/null
isMounted "${'$'}R/dev/pts" || mount -t devpts devpts "${'$'}R/dev/pts" 2>/dev/null
isMounted "${'$'}R/proc"    || mount -t proc proc "${'$'}R/proc" 2>/dev/null
# 旧会话留下的 proc 挂载可能属于别的 pid 命名空间（目录空、/proc/self/exe 不可用），
# codex 等工具依赖它定位自身可执行文件，这里发现不可用就再叠挂一层新的 proc。
[ -e "${'$'}R/proc/self/status" ] || mount -t proc proc "${'$'}R/proc" 2>/dev/null
isMounted "${'$'}R/sys"     || mount -t sysfs sysfs "${'$'}R/sys" 2>/dev/null
isMounted "${'$'}R/workspace" || mount --bind /data/local/tmp/agy/linux/workspace "${'$'}R/workspace" 2>/dev/null
isMounted "${'$'}R/sdcard"  || mount --bind /storage/emulated/0 "${'$'}R/sdcard" 2>/dev/null
isMounted "${'$'}R/data" || mount --bind /data "${'$'}R/data" 2>/dev/null
# 手机本体能力：chroot 里也能执行 Android 的 am / input / dumpsys / wm / getprop / screencap（phone-ctl 依赖它们）
isMounted "${'$'}R/system" || mount --rbind /system "${'$'}R/system" 2>/dev/null
[ -e "${'$'}R/system/bin/app_process64" ] || mount --rbind /system "${'$'}R/system" 2>/dev/null
isMounted "${'$'}R/apex" || mount --rbind /apex "${'$'}R/apex" 2>/dev/null
[ -d "${'$'}R/apex/com.android.runtime" ] || mount --rbind /apex "${'$'}R/apex" 2>/dev/null
isMounted "${'$'}R/linkerconfig" || mount --bind /linkerconfig "${'$'}R/linkerconfig" 2>/dev/null
isMounted "${'$'}R/vendor" || mount --rbind /vendor "${'$'}R/vendor" 2>/dev/null
[ -d /system_ext ] && { isMounted "${'$'}R/system_ext" || mount --rbind /system_ext "${'$'}R/system_ext" 2>/dev/null; }
[ -d /product ] && { isMounted "${'$'}R/product" || mount --rbind /product "${'$'}R/product" 2>/dev/null; }
# App 私有目录挂进 chroot：phone-ctl（含它写完的 bridge.env）与宿主实时共享
isMounted "${'$'}R/usr/local/lib/agyapp/host" || mount --bind ${shq(filesDir)} "${'$'}R/usr/local/lib/agyapp/host" 2>/dev/null
cat > "${'$'}R/usr/local/bin/phone-ctl" <<'EOS'
#!/system/bin/sh
export AGY_BRIDGE_ENV="${'$'}{AGY_BRIDGE_ENV:-/usr/local/lib/agyapp/host/bridge.env}"
export AGY_TMP_DIR="${'$'}{AGY_TMP_DIR:-/tmp/agyapp}"
export AGY_LAUNCH_MODE="${'$'}{AGY_LAUNCH_MODE:-SPLIT}"
mkdir -p "${'$'}AGY_TMP_DIR" 2>/dev/null
exec /system/bin/sh /usr/local/lib/agyapp/host/bin/phone-ctl "${'$'}@"
EOS
chmod 755 "${'$'}R/usr/local/bin/phone-ctl" 2>/dev/null
exec chroot "${'$'}R" /usr/bin/env -i HOME="/root/.agyapp-backends/${'$'}H" TERM=xterm-256color LANG=C.UTF-8 DEBIAN_FRONTEND=noninteractive AGY_BRIDGE_ENV=/usr/local/lib/agyapp/host/bridge.env AGY_TMP_DIR=/tmp/agyapp AGY_LAUNCH_MODE=SPLIT PATH="/root/.agyapp-backends/${'$'}H/.local/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/system/bin:/system/xbin" "${'$'}@"
"""

    /** 写/更新 linux-acp-run 脚本到 app 私有目录，返回脚本路径。 */
    fun ensureLinuxRunner(ctx: Context): String {
        val dir = File(ctx.filesDir, "backends").apply { mkdirs() }
        val f = File(dir, "linux-acp-run")
        val text = runnerScript(ctx.filesDir.absolutePath)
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
        val command = if (spec.builtin) {
            // 通用凭据注入：.agyapp-env 里的 KEY=VALUE 全部导出（Gemini/OpenAI/Qwen/Pi/OpenCode 各自读取自己的变量）；
            // Claude 另外认 App 保存的 setup-token 长效 OAuth token，其次才是 API Key。
            val tail = (listOf(spec.command) + spec.args).joinToString(" ") { shq(it) }
            val script = buildString {
                append("if [ -s \"${'$'}HOME/.agyapp-env\" ]; then set -a; . \"${'$'}HOME/.agyapp-env\"; set +a; fi; ")
                if (spec.id == "claude") {
                    append("if [ -s \"${'$'}HOME/.agyapp-oauth-token\" ]; then ")
                    append("CLAUDE_CODE_OAUTH_TOKEN=\"${'$'}(cat \"${'$'}HOME/.agyapp-oauth-token\")\"; export CLAUDE_CODE_OAUTH_TOKEN; ")
                    append("elif [ -s \"${'$'}HOME/.agyapp-api-key\" ]; then ")
                    append("ANTHROPIC_API_KEY=\"${'$'}(cat \"${'$'}HOME/.agyapp-api-key\")\"; export ANTHROPIC_API_KEY; fi; ")
                }
                append("exec $tail")
            }
            listOf("sh", "-c", script)
        } else listOf(spec.command) + spec.args
        val parts = (listOf("/system/bin/sh", runner, spec.id) + command)
            .joinToString(" ") { shq(it) }
        return "exec $parts"
    }

    /** 命令是否真的能跑：绝对路径看可执行位；裸命令名用 sh -c command -v 查 PATH（linux 后端在 chroot 里查）。 */
    fun probe(ctx: Context, spec: BackendSpec): Boolean {
        if (spec.id == OPENAI_ID) return openAiConfig(ctx).configured
        if (!spec.builtin && !isValidBackendCommand(spec.command)) return false
        if (spec.viaLinux) {
            val runner = ensureLinuxRunner(ctx)
            val shCmd = "command -v " + shq(spec.command) + " 2>/dev/null"
            val p = runCatching {
                RuntimeEnv.exec("/system/bin/sh ${shq(runner)} ${shq(spec.id)} sh -c ${shq(shCmd)}")
            }.getOrNull() ?: return false
            val (_, rawOut) = drainProcess(p, 8000L)
            val out = rawOut.trim()
            return out.lineSequence().any { it.trim().startsWith("/") }
        }
        if (spec.command.startsWith("/")) return runCatching { File(spec.command).canExecute() }.getOrDefault(false)
        val home = homeDir(spec)
        val path = pathFor(home)
        val p = runCatching { RuntimeEnv.exec("PATH=${shq(path)} command -v ${shq(spec.command)} 2>/dev/null") }
            .getOrNull() ?: return false
        val (_, rawOut) = drainProcess(p, 5000L)
        return rawOut.trim().startsWith("/")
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

    /**
     * 安装内置预设指定的全局 npm 包。
     * [onProgress] 在安装过程中持续回调 npm 的最新一行输出（给界面显示进度）；[onDone] 结束时回调 (是否成功, 输出尾部)。
     */
    fun linuxNpmInstall(
        pkg: String,
        backendId: String = "installer",
        onProgress: (String) -> Unit = {},
        onDone: (Boolean, String) -> Unit = { _, _ -> },
    ) {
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
                val tail = ArrayDeque<String>()
                var lastEmit = 0L
                val reader = Thread {
                    runCatching {
                        p.inputStream.bufferedReader().forEachLine { raw ->
                            val t = raw.trim().replace(Regex("\u001b\\[[0-9;?]*[ -/]*[@-~]"), "")
                            if (t.isNotEmpty()) {
                                tail.addLast(t)
                                if (tail.size > 40) tail.removeFirst()
                                val now = System.currentTimeMillis()
                                if (now - lastEmit > 300L) {
                                    lastEmit = now
                                    runCatching { onProgress(t.takeLast(80)) }
                                }
                            }
                        }
                    }
                }.apply { isDaemon = true; start() }
                val finished = runCatching { p.waitFor(600, java.util.concurrent.TimeUnit.SECONDS) }.getOrDefault(false)
                if (!finished) {
                    runCatching { p.destroyForcibly() }
                    reader.interrupt()
                }
                runCatching { reader.join(1500) }
                val exit = if (finished) runCatching { p.exitValue() }.getOrDefault(-1) else -9
                (exit == 0) to tail.joinToString("\n").takeLast(600)
            }.getOrElse { false to (it.message ?: "安装失败") }
            onDone(r.first, r.second)
        }.start()
    }

    // ---------- 登录 / 凭据 ----------

    /** 哪些内置 Linux 后端在应用内有「登录 / 凭据」入口。 */
    fun supportsLogin(spec: BackendSpec): Boolean =
        spec.builtin && spec.viaLinux && spec.id in setOf("codex", "claude", "gemini", "opencode", "qwen", "pi")

    /** 支持浏览器 / 交互式 OAuth 登录（打印登录链接）的后端。 */
    fun supportsBrowserLogin(spec: BackendSpec): Boolean =
        spec.builtin && spec.viaLinux && spec.id in setOf("codex", "claude")

    /** 后端「登录」弹窗里要填的环境变量字段；null 表示该后端没有 API Key 输入框。 */
    fun keyFields(spec: BackendSpec): List<KeyField>? = when {
        !spec.builtin || !spec.viaLinux -> null
        spec.id == "codex" -> listOf(
            KeyField("OPENAI_API_KEY", "OpenAI API Key", "sk-...", linkUrl = "https://platform.openai.com/api-keys"),
        )
        spec.id == "claude" -> listOf(
            KeyField("ANTHROPIC_API_KEY", "Anthropic API Key", "sk-ant-...", linkUrl = "https://console.anthropic.com/settings/keys"),
        )
        spec.id == "gemini" -> listOf(
            KeyField("GEMINI_API_KEY", "Gemini API Key", "AIza...", linkUrl = "https://aistudio.google.com/apikey"),
        )
        spec.id == "qwen" -> listOf(
            KeyField("OPENAI_API_KEY", "API Key", "sk-...", linkUrl = "https://bailian.console.aliyun.com/?apiKey=1"),
            KeyField("OPENAI_BASE_URL", "Base URL（可选）", "https://dashscope.aliyuncs.com/compatible-mode/v1", optional = true),
            KeyField("OPENAI_MODEL", "模型（可选）", "qwen3-coder-plus", optional = true),
        )
        spec.id == "opencode" -> listOf(
            KeyField("OPENAI_API_KEY", "OpenAI API Key（可选）", "sk-...", optional = true),
            KeyField("ANTHROPIC_API_KEY", "Anthropic API Key（可选）", "sk-ant-...", optional = true),
            KeyField("GEMINI_API_KEY", "Gemini API Key（可选）", "AIza...", optional = true),
        )
        spec.id == "pi" -> listOf(
            KeyField("ANTHROPIC_API_KEY", "Anthropic API Key（可选）", "sk-ant-...", optional = true),
            KeyField("OPENAI_API_KEY", "OpenAI API Key（可选）", "sk-...", optional = true),
            KeyField("GEMINI_API_KEY", "Gemini API Key（可选）", "AIza...", optional = true),
            KeyField("OPENROUTER_API_KEY", "OpenRouter API Key（可选）", "sk-or-...", optional = true),
        )
        else -> null
    }

    /**
     * 把 Android 侧路径翻译成 Linux 环境（chroot）里可见的等价路径。
     *
     * runner 只把共享存储挂到 chroot 的 /sdcard（以及 /workspace），没有 /storage/emulated/0；
     * App 默认工作区是 /storage/emulated/0/Android/data/<pkg>/files 或 /sdcard/...，
     * 直接把 Android 路径当 cwd 传给 Linux 后端（opencode 会 realPath(cwd)）会 ENOENT → 「OpenCode service failure」。
     * 其它无法映射的路径（如 /data/local/tmp/... 自定义工作区）落到 /workspace（runner 已挂）。
     */
    fun linuxPathFor(hostPath: String): String {
        val p = hostPath.trim().trimEnd('/').ifEmpty { "/" }
        val rel = when {
            p == "/storage/emulated/0" || p == "/storage/self/primary" -> ""
            p.startsWith("/storage/emulated/0/") -> p.removePrefix("/storage/emulated/0")
            p.startsWith("/storage/self/primary/") -> p.removePrefix("/storage/self/primary")
            p == "/sdcard" || p.startsWith("/sdcard/") -> return p
            p == "/workspace" || p.startsWith("/workspace/") -> return p
            p == "/data" || p.startsWith("/data/") -> return p
            else -> return "/workspace"
        }
        return if (rel.isEmpty()) "/sdcard" else "/sdcard$rel"
    }

    /** 给登录弹窗的一句说明。 */
    fun loginSummary(spec: BackendSpec): String = when (spec.id) {
        "codex" -> "用 OpenAI API Key 登录，或走浏览器登录（codex login）；凭据存在 Codex 独立 HOME。API 单独计费。"
        "claude" -> "用 Anthropic API Key，或「使用浏览器登录」走 Claude 订阅登录（setup-token 长效 OAuth token，保存在本机 Claude 独立 HOME）。"
        "gemini" -> "粘贴 Google AI Studio 的 Gemini API Key；保存后重启后端生效。"
        "qwen" -> "粘贴 API Key（OpenAI 兼容，如阿里云百炼 / QwenCloud）；可另填 Base URL 与模型，留空用默认。"
        "opencode" -> "OpenCode 免登录即可用自带的免费模型；要接更多提供方可在下面填对应 API Key（全留空则只用免费模型）。"
        "pi" -> "Pi 需要至少配置一个提供方的 API Key；填哪个就启用哪个提供方。"
        else -> "在 agy 独立 Linux 环境里配置该后端的登录凭据。"
    }

    // 由 runner 在独立 HOME 内检查，应用 UID 无法直接读取 root 目录。
    fun isLoggedIn(ctx: Context, spec: BackendSpec): Boolean {
        if (!supportsLogin(spec)) return false
        val check = when (spec.id) {
            "claude" -> "sh -c " + shq("""test -s "${'$'}HOME/.agyapp-api-key" || test -s "${'$'}HOME/.agyapp-oauth-token" || test -s "${'$'}HOME/.claude/.credentials.json" """)
            "codex" -> "codex login status"
            else -> "sh -c " + shq("""grep -qE '^(GEMINI_API_KEY|OPENAI_API_KEY|ANTHROPIC_API_KEY|OPENROUTER_API_KEY)=' "${'$'}HOME/.agyapp-env" 2>/dev/null""")
        }
        return runCatching {
            val p = RuntimeEnv.exec("/system/bin/sh ${shq(ensureLinuxRunner(ctx))} ${shq(spec.id)} $check >/dev/null 2>&1")
            drainProcess(p, 8000L).first == 0
        }.getOrDefault(false)
    }

    private fun cleanValue(v: String): String {
        val t = v.trim()
        return if (ENV_VALUE_RE.matches(t)) t else ""
    }

    /**
     * 保存登录凭据（values 的 key 是 [KeyField.env]）：
     *  - codex：`codex login --with-api-key` 写进 Codex 凭据；
     *  - claude：API Key 写 Claude 独立 HOME 的 .agyapp-api-key（启动时导出 ANTHROPIC_API_KEY）；
     *  - gemini / qwen / pi / opencode：写进独立 HOME 的 .agyapp-env（启动前 source 导出）。
     */
    fun saveKey(ctx: Context, spec: BackendSpec, values: Map<String, String>): Boolean {
        val fields = keyFields(spec) ?: return false
        val cleaned = fields.associate { f -> f.env to cleanValue(values[f.env].orEmpty()) }
        val required = fields.filter { !it.optional }
        if (required.any { cleaned[it.env].orEmpty().isEmpty() }) return false
        val anyFilled = cleaned.values.any { it.isNotEmpty() }
        if (!anyFilled) {
            // opencode 允许把可选 Key 全清空（回到免登录免费模型）
            if (spec.id == "opencode") return writeEnvFile(ctx, spec, cleaned)
            return false
        }
        return when (spec.id) {
            "codex" -> saveCodexKey(ctx, spec, cleaned["OPENAI_API_KEY"].orEmpty())
            "claude" -> saveClaudeApiKey(ctx, spec, cleaned["ANTHROPIC_API_KEY"].orEmpty())
            else -> writeEnvFile(ctx, spec, cleaned)
        }
    }

    private fun saveCodexKey(ctx: Context, spec: BackendSpec, key: String): Boolean {
        if (key.isEmpty() || key.any { it.isWhitespace() }) return false
        val p = RuntimeEnv.exec("/system/bin/sh ${shq(ensureLinuxRunner(ctx))} ${shq(spec.id)} codex login --with-api-key >/dev/null 2>&1")
        return try {
            p.outputStream.bufferedWriter().use { it.write(key) }
            p.waitFor() == 0
        } finally {
            p.destroy()
        }
    }

    private fun saveClaudeApiKey(ctx: Context, spec: BackendSpec, key: String): Boolean {
        if (key.isEmpty() || key.any { it.isWhitespace() }) return false
        val script = """
            set -eu
            umask 077
            cd "${'$'}HOME"
            tmp=$(mktemp .agyapp-key.XXXXXX)
            trap 'rm -f "${'$'}tmp"' EXIT
            cat > "${'$'}tmp"
            test -s "${'$'}tmp"
            mv -fT "${'$'}tmp" .agyapp-api-key
        """.trimIndent()
        val p = RuntimeEnv.exec("/system/bin/sh ${shq(ensureLinuxRunner(ctx))} ${shq(spec.id)} sh -c ${shq(script)} >/dev/null 2>&1")
        return try {
            p.outputStream.bufferedWriter().use { it.write(key) }
            p.waitFor() == 0
        } finally {
            p.destroy()
        }
    }

    /** 把各 KeyField 的值写进后端独立 HOME 的 .agyapp-env（单引号包裹，启动时 source 导出）。 */
    private fun writeEnvFile(ctx: Context, spec: BackendSpec, values: Map<String, String>): Boolean {
        val fields = keyFields(spec) ?: return false
        val lines = fields.mapNotNull { f ->
            val v = values[f.env].orEmpty().trim()
            if (v.isEmpty()) null
            else if (!ENV_VALUE_RE.matches(v)) return false
            else f.env + "='" + v.replace("'", "'\\''") + "'"
        }
        val script = if (lines.isEmpty()) {
            "rm -f \"${'$'}HOME/.agyapp-env\""
        } else {
            val printfArgs = lines.joinToString(" ") { shq(it) }
            "umask 077; printf '%s\\n' $printfArgs > \"${'$'}HOME/.agyapp-env\"; chmod 600 \"${'$'}HOME/.agyapp-env\""
        }
        return runRunnerSilent(ctx, spec, script)
    }

    private fun runRunnerSilent(ctx: Context, spec: BackendSpec, script: String): Boolean {
        val runner = runCatching { ensureLinuxRunner(ctx) }.getOrNull() ?: return false
        val cmd = "/system/bin/sh " + shq(runner) + " " + shq(spec.id) + " sh -c " + shq(script) + " >/dev/null 2>&1"
        return runCatching { RuntimeEnv.exec(cmd).waitFor() == 0 }.getOrDefault(false)
    }

    /** 读回当前保存的凭据字段（给登录弹窗回填）。 */
    fun loadEnvValues(ctx: Context, spec: BackendSpec): Map<String, String> {
        val fields = keyFields(spec) ?: return emptyMap()
        val runner = runCatching { ensureLinuxRunner(ctx) }.getOrNull() ?: return emptyMap()
        if (spec.id == "codex") return emptyMap()
        if (spec.id == "claude") {
            val p = runCatching {
                RuntimeEnv.exec("/system/bin/sh " + shq(runner) + " " + shq(spec.id) + " sh -c " + shq("cat \"\$HOME/.agyapp-api-key\" 2>/dev/null"))
            }.getOrNull() ?: return emptyMap()
            val (_, raw) = drainProcess(p, 5000L)
            val key = raw.trim()
            return if (key.isEmpty()) emptyMap() else mapOf("ANTHROPIC_API_KEY" to key)
        }
        val p = runCatching {
            RuntimeEnv.exec("/system/bin/sh " + shq(runner) + " " + shq(spec.id) + " sh -c " + shq("cat \"\$HOME/.agyapp-env\" 2>/dev/null"))
        }.getOrNull() ?: return emptyMap()
        val (_, out) = drainProcess(p, 5000L)
        val allowed = fields.map { it.env }.toSet()
        val map = linkedMapOf<String, String>()
        out.lines().forEach { line ->
            val i = line.indexOf('=')
            if (i <= 0) return@forEach
            val k = line.substring(0, i).trim()
            if (k !in allowed) return@forEach
            var v = line.substring(i + 1).trim()
            if (v.length >= 2 && v.startsWith("'") && v.endsWith("'")) {
                v = v.substring(1, v.length - 1).replace("'\\''", "'")
            } else if (v.length >= 2 && v.startsWith("\"") && v.endsWith("\"")) {
                v = v.substring(1, v.length - 1)
            }
            if (v.isNotEmpty()) map[k] = v
        }
        return map
    }

    fun claudeOAuthReady(ctx: Context, spec: BackendSpec): Boolean {
        val runner = runCatching { ensureLinuxRunner(ctx) }.getOrNull() ?: return false
        return runCatching {
            RuntimeEnv.exec("/system/bin/sh " + shq(runner) + " " + shq(spec.id) + " sh -c " + shq("test -s \"${'$'}HOME/.agyapp-oauth-token\"")).waitFor() == 0
        }.getOrDefault(false)
    }

    private fun saveClaudeOAuthToken(ctx: Context, spec: BackendSpec, token: String): Boolean {
        val runner = runCatching { ensureLinuxRunner(ctx) }.getOrNull() ?: return false
        val script = "umask 077; printf '%s' " + shq(token) + " > \"${'$'}HOME/.agyapp-oauth-token\"; chmod 600 \"${'$'}HOME/.agyapp-oauth-token\""
        return runCatching {
            val p = RuntimeEnv.exec("/system/bin/sh " + shq(runner) + " " + shq(spec.id) + " sh -c " + shq(script))
            p.waitFor() == 0
        }.getOrDefault(false)
    }

    @Volatile private var loginProc: Process? = null
    @Volatile private var loginPidFile: String = ""

    /** 结束当前登录进程（关闭弹窗时调用）：只杀本次记录的登录进程及进程组，不再全机 pkill -f。 */
    fun stopLogin() {
        val p = loginProc
        loginProc = null
        runCatching { p?.destroyForcibly() }
        val pidFile = loginPidFile
        loginPidFile = ""
        val pid = runCatching { File(pidFile).readText().trim().toIntOrNull() }.getOrNull()
        if (pid != null && pid > 1) {
            runCatching {
                RuntimeEnv.exec("kill -9 -$pid 2>/dev/null; kill -9 $pid 2>/dev/null").waitFor()
            }
        }
        if (pidFile.isNotEmpty()) runCatching { File(pidFile).delete() }
    }

    /** 把弹窗里粘贴的授权码写回登录进程（Claude setup-token 用）；成功返回 true。 */
    fun submitLoginCode(code: String): Boolean {
        val p = loginProc ?: return false
        val c = code.trim()
        if (c.isEmpty()) return false
        return runCatching {
            p.outputStream.write((c + "\r").toByteArray())
            p.outputStream.flush()
            true
        }.getOrDefault(false)
    }

    private val ANSI_CSI = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]")
    private val CLAUDE_OAUTH_TOKEN = Regex("""sk-ant-oat[A-Za-z0-9_\-]+""")
    private val CLAUDE_OAUTH_URL = Regex("""https://claude\.ai/oauth/authorize\?[A-Za-z0-9%&_=.\-]+""")
    private val LOGIN_URL = Regex("""https://[^\s"'<>]+""")
    private val LOGIN_SECRET_RE = Regex("sk-ant-[A-Za-z0-9_\\-]+|sk-[A-Za-z0-9_\\-]+")

    /** 登录输出回调前遮蔽 API Key / OAuth token 片段。 */
    internal fun maskLoginSecrets(s: String): String = LOGIN_SECRET_RE.replace(s, "***")

    /**
     * 启动后端登录进程（在 agy 独立 Linux 环境里跑浏览器/OAuth 登录），输出行回调给 UI。
     *  - codex：`codex login`（普通管道），打印本地 1455 回调登录链接；
     *  - claude：走 PTY 跑内置 claude-agent-sdk 的 `cli.js setup-token`，打印 claude.ai 登录链接；
     *    用户粘贴授权码后输出长效 OAuth token，这里捕获并写进 Claude 独立 HOME 的 .agyapp-oauth-token。
     */
    fun startLogin(
        ctx: Context,
        spec: BackendSpec,
        onLine: (String) -> Unit,
        onExit: (Int) -> Unit,
        onUrl: (String) -> Unit = {},
    ): Process? {
        val runner = runCatching { ensureLinuxRunner(ctx) }.getOrNull() ?: return null
        if (spec.id == "codex") {
            val pidFile = File(ctx.cacheDir, "login_codex.pid").absolutePath
            runCatching { File(pidFile).delete() }
            val inner = "/system/bin/sh " + shq(runner) + " " + shq(spec.id) + " codex login"
            val cmd = "echo \$\$ > " + shq(pidFile) + "; exec " + inner
            return runCatching {
                val p = RuntimeEnv.exec(cmd)
                loginProc = p
                loginPidFile = pidFile
                Thread {
                    var urlSent = false
                    runCatching {
                        p.inputStream.bufferedReader().forEachLine { line ->
                            onLine(maskLoginSecrets(line))
                            if (!urlSent) {
                                LOGIN_URL.find(line)?.value?.let { u ->
                                    urlSent = true
                                    onUrl(maskLoginSecrets(u.trimEnd('.', ',', ')', ']', '\'')))
                                }
                            }
                        }
                    }
                    val finished = runCatching { p.waitFor(15, java.util.concurrent.TimeUnit.MINUTES) }.getOrDefault(false)
                    if (!finished) runCatching { p.destroyForcibly() }
                    val code = if (finished) runCatching { p.exitValue() }.getOrDefault(-1) else -9
                    if (loginProc === p) loginProc = null
                    onExit(code)
                }.start()
                p
            }.getOrNull()
        }
        if (spec.id != "claude") return null
        val pty = File(ctx.applicationInfo.nativeLibraryDir, "libagypty.so")
        if (!pty.isFile) return null
        val script = "pkg=\$(dirname \"\$(dirname \"\$(readlink -f \"\$(command -v claude-code-acp)\")\")\"); " +
            "cli=\"\$pkg/node_modules/@anthropic-ai/claude-agent-sdk/cli.js\"; " +
            "[ -f \"\$cli\" ] || { echo \"找不到 Claude setup-token 组件：\$cli\"; exit 127; }; " +
            "exec node \"\$cli\" setup-token"
        val pidFile = File(ctx.cacheDir, "login_claude.pid").absolutePath
        runCatching { File(pidFile).delete() }
        val inner = listOf(pty.absolutePath, "/system/bin/sh", runner, spec.id, "sh", "-c", script)
            .joinToString(" ") { shq(it) }
        val cmd = "echo \$\$ > " + shq(pidFile) + "; exec " + inner
        return runCatching {
            val p = RuntimeEnv.exec(cmd)
            loginProc = p
            loginPidFile = pidFile
            Thread {
                val compact = StringBuilder()
                var saved = false
                var urlSent = false
                runCatching {
                    val buf = ByteArray(1024)
                    val inp = p.inputStream
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        val chunk = ANSI_CSI.replace(String(buf, 0, n), "")
                        chunk.split('\n').forEach { ln -> if (ln.isNotBlank()) onLine(maskLoginSecrets(ln.trimEnd('\r'))) }
                        compact.append(chunk)
                        if (compact.length > 24000) compact.delete(0, compact.length - 12000)
                        // 终端会在 80 列处折行：去掉换行再匹配 URL / token
                        val flat = compact.toString().replace("\r", "").replace("\n", "")
                        if (!urlSent) {
                            CLAUDE_OAUTH_URL.find(flat)?.let { m ->
                                urlSent = true
                                onUrl(m.value)
                            }
                        }
                        if (saved) continue
                        CLAUDE_OAUTH_TOKEN.find(flat)?.let { m ->
                            saved = saveClaudeOAuthToken(ctx, spec, m.value)
                            runCatching { p.destroy() }
                        }
                    }
                }
                val finished = runCatching { p.waitFor(15, java.util.concurrent.TimeUnit.MINUTES) }.getOrDefault(false)
                if (!finished) runCatching { p.destroyForcibly() }
                val code = if (finished) runCatching { p.exitValue() }.getOrDefault(-1) else -9
                if (!saved) {
                    val flat = compact.toString().replace("\r", "").replace("\n", "")
                    CLAUDE_OAUTH_TOKEN.find(flat)?.let { m ->
                        saved = saveClaudeOAuthToken(ctx, spec, m.value)
                    }
                }
                if (loginProc === p) loginProc = null
                onExit(if (saved) 0 else code)
            }.start()
            p
        }.getOrNull()
    }

    /**
     * Codex（ChatGPT 套餐）额度：临时起一个 `codex app-server`，发 initialize + account/rateLimits/read，
     * 返回 result（含 rateLimits.primary = 5 小时窗口、secondary = 每周窗口的 usedPercent / resetsAt / windowDurationMins，
     * 以及 planType、credits）。需要 Codex 已登录；未登录 / API Key 模式 / 超时返回 null。
     *
     * 为什么不用 `codex` 的某个子命令：CLI 没有额度子命令，只有 app-server 的 JSON-RPC 暴露了这份数据。
     */
    fun codexRateLimits(ctx: Context, timeoutMs: Long = 45_000): org.json.JSONObject? {
        val runner = runCatching { ensureLinuxRunner(ctx) }.getOrNull() ?: return null
        val cmd = "/system/bin/sh " + shq(runner) + " codex sh -c " + shq("exec codex app-server 2>/dev/null")
        val p = runCatching { RuntimeEnv.exec(cmd) }.getOrNull() ?: return null
        var result: org.json.JSONObject? = null
        val done = java.util.concurrent.CountDownLatch(1)
        Thread {
            try {
                val w = p.outputStream.bufferedWriter()
                w.write(org.json.JSONObject().put("id", 1).put("method", "initialize")
                    .put("params", org.json.JSONObject().put("clientInfo", org.json.JSONObject().put("name", "agyapp").put("version", "1.0")))
                    .toString() + "\n")
                w.write(org.json.JSONObject().put("id", 2).put("method", "account/rateLimits/read")
                    .put("params", org.json.JSONObject()).toString() + "\n")
                w.flush()
                val reader = p.inputStream.bufferedReader()
                while (result == null) {
                    val line = reader.readLine() ?: break
                    val t = line.trim()
                    if (t.isEmpty() || !t.startsWith("{")) continue
                    val o = runCatching { org.json.JSONObject(t) }.getOrNull() ?: continue
                    if (o.optInt("id", -1) == 2) {
                        result = o.optJSONObject("result")
                        break
                    }
                }
            } catch (_: Throwable) {
            } finally {
                done.countDown()
            }
        }.start()
        runCatching { done.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS) }
        runCatching { p.destroy() }
        return result
    }

       /** 在 Linux 环境里跑一段 shell 脚本，拿回 (退出码, 输出)。用于调各后端的 HTTP 额度接口。 */
    private fun runRunnerCapture(ctx: Context, spec: BackendSpec, script: String, timeoutMs: Long = 30_000): Pair<Int, String> {
        val runner = runCatching { ensureLinuxRunner(ctx) }.getOrNull() ?: return (-1) to ""
        val cmd = "/system/bin/sh " + shq(runner) + " " + shq(spec.id) + " sh -c " + shq(script)
        return runCatching {
            val p = RuntimeEnv.exec(cmd)
            var out = ""
            val t = Thread {
                out = runCatching { p.inputStream.bufferedReader().readText() }.getOrDefault("")
            }.apply { start() }
            val finished = p.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            if (!finished) {
                runCatching { p.destroy() }
                return@runCatching (-2) to ""
            }
            t.join(1500)
            (p.exitValue()) to out
        }.getOrElse { (-1) to "" }
    }

    /**
     * Claude Code（Claude 订阅）额度：调 `GET https://api.anthropic.com/api/oauth/usage`
     * （与 claude CLI 的 `/usage` 同一个接口，claude-agent-sdk cli.js 里就是这么调的）：
     *  - Authorization: Bearer <OAuth access token>；
     *  - anthropic-beta: oauth-2025-04-20；
     *  - 返回 five_hour / seven_day / seven_day_sonnet / seven_day_opus，各含 utilization（0~1）与 resets_at。
     *
     * Token 来源（按优先级）：
     *  1) `$HOME/.claude/.credentials.json` 的 claudeAiOauth.accessToken（claude 自己登录时写的，带过期时间）；
     *  2) `$HOME/.agyapp-oauth-token`（本 App「使用浏览器登录」setup-token 保存的长效 OAuth token）。
     * 只有 API Key（.agyapp-api-key）时没有订阅额度可查 → 返回 null。
     *
     * 返回的是原始 HTTP 正文（JSON）；调用方解析。拿不到时返回 (null, 原因)。
     */
    fun claudeUsage(ctx: Context, spec: BackendSpec): Pair<org.json.JSONObject?, String> {
        val script = """
            if [ -s "${'$'}HOME/.agyapp-env" ]; then set -a; . "${'$'}HOME/.agyapp-env" 2>/dev/null; set +a; fi
            tok=""
            if [ -s "${'$'}HOME/.claude/.credentials.json" ]; then
              tok=${'$'}(node -e 'try{const fs=require("fs");const j=JSON.parse(fs.readFileSync(process.env.HOME+"/.claude/.credentials.json","utf8"));const o=j.claudeAiOauth||{};if(o.accessToken&&(!o.expiresAt||o.expiresAt>Date.now()))process.stdout.write(o.accessToken)}catch(e){}' 2>/dev/null)
            fi
            if [ -z "${'$'}tok" ] && [ -s "${'$'}HOME/.agyapp-oauth-token" ]; then tok=${'$'}(cat "${'$'}HOME/.agyapp-oauth-token"); fi
            if [ -z "${'$'}tok" ]; then echo "__NO_TOKEN__"; exit 3; fi
            curl -sS -m 15 -H "Authorization: Bearer ${'$'}tok" -H "anthropic-beta: oauth-2025-04-20" -H "Content-Type: application/json" -H "User-Agent: claude-code/2.1.44" "https://api.anthropic.com/api/oauth/usage"
        """.trimIndent()
        val (code, out) = runRunnerCapture(ctx, spec, script)
        if (out.contains("__NO_TOKEN__")) return null to "未登录 Claude 订阅（没有 OAuth token），只有 API Key 时无法查询订阅额度"
        if (out.isBlank()) return null to if (code == -2) "请求超时" else "没有返回内容（退出码 $code）"
        val obj = runCatching { org.json.JSONObject(out.trim()) }.getOrNull()
        if (obj == null) return null to "返回不是 JSON：${out.trim().take(120)}"
        if (obj.has("error")) {
            val err = obj.opt("error")
            val msg = when (err) {
                is org.json.JSONObject -> err.optString("message").ifEmpty { err.toString() }
                else -> err.toString()
            }
            return null to "接口返回错误：${msg.take(160)}"
        }
        return obj to ""
    }

    private fun shq(x: String) = "'" + x.replace("'", "'\\''") + "'"
}
