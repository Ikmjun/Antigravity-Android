package com.agyapp.client

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.net.URL
import java.security.MessageDigest

data class SavedAccount(
    val id: String,
    val email: String,
    val displayName: String,
    val avatarUrl: String = "",
    val avatarLocalPath: String = "",
    val lastUsedAt: Long = 0L,
)

object AccountVault {
    /**
     * 当前 CLI 写出的凭证文件名。
     *
     * 2026-12 实测：新版 CLI 写的是 `antigravity-oauth-token-unified`，
     * 旧版是 `antigravity-oauth-token`。App 之前只认后者，导致「CLI 明明已登录
     * （login --status 显示 Signed in as ...）但 App 仍显示未登录」。
     * 两个都认，且优先取当前版本的。
     */
    private val TOKEN_CANDIDATES: List<String> get() = listOf(
        "${HOME_DIR}/.gemini/antigravity-cli/antigravity-oauth-token-unified",
        "${HOME_DIR}/.gemini/antigravity-cli/antigravity-oauth-token",
        "${HOME_DIR}/.gemini/antigravity-oauth-token",
    )

    /** 实际存在的那个凭证文件；都不存在时返回首选路径（写新登录时用）。 */
    val ACTIVE_TOKEN: String
        get() = TOKEN_CANDIDATES.firstOrNull { java.io.File(it).isFile } ?: TOKEN_CANDIDATES[0]

    /**
     * 新版 CLI 的 unified 凭证配套的会话标记文件。
     *
     * 实测（2026-12-20）：CLI 只有看到这枚文件才会认 `antigravity-oauth-token-unified`；
     * 缺它时哪怕 token 还没过期，`antigravity usage/-p` 也直接报 "Please sign in"（等于登录掉了）。
     * 补一个空文件后立刻恢复，并且能拿 refresh_token 自动续期。
     * 发起登录前 App 会先跑一次 `antigravity logout`，标记会随之消失，所以登录成功后必须补回来。
     */
    private val UNIFIED_TOKEN get() = "${HOME_DIR}/.gemini/antigravity-cli/antigravity-oauth-token-unified"
    private val UNIFIED_SESSION get() = "${HOME_DIR}/.gemini/antigravity-cli/antigravity-oauth-token-unified-session"

    /** 有 unified 凭证就确保配套的 -unified-session 标记存在（登录 / 切号 / 换环境 / 启动 ACP 前兜底）。 */
    fun ensureUnifiedSession() {
        execSu(
            "if [ -f ${shq(UNIFIED_TOKEN)} ]; then " +
                "if [ ! -f ${shq(UNIFIED_SESSION)} ]; then : > ${shq(UNIFIED_SESSION)} 2>/dev/null; fi; " +
                "chmod 600 ${shq(UNIFIED_SESSION)} 2>/dev/null; fi; true",
        )
    }

    private val LEGACY_TOKEN: String get() = "${HOME_DIR}/.gemini/antigravity-oauth-token"
    val VAULT_DIR: String get() = "${RuntimeEnv.agyRoot()}/accounts"

    private fun shq(s: String): String = "'" + s.replace("'", "'\"'\"'") + "'"

    private fun execSu(cmd: String): Pair<Int, String> = safeRun("AccountVault.execSu") {
        val p = RuntimeEnv.exec(cmd)
        val out = p.inputStream.bufferedReader().readText()
        val code = p.waitFor()
        code to out
    } ?: (-1 to "")

    fun tokenHash(token: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(16)
    }

    /** 尝试修复末尾多余的 `}`（最多截断 3 个），校验花括号配平且以 `{` 开头、`}` 结尾。 */
    fun repairJsonTrailingBraces(raw: String): String? {
        var candidate = raw.trim()
        if (!candidate.startsWith("{")) return null
        for (trimCount in 0..3) {
            if (isBalancedJsonObject(candidate)) return candidate
            if (candidate.endsWith("}")) {
                candidate = candidate.dropLast(1).trimEnd()
            } else {
                break
            }
        }
        return null
    }

    private fun isBalancedJsonObject(s: String): Boolean {
        if (!s.startsWith("{") || !s.endsWith("}")) return false
        var depth = 0
        var inString = false
        var escaped = false
        for (i in s.indices) {
            val ch = s[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth < 0) return false
                        if (depth == 0 && i != s.lastIndex) return false
                    }
                }
            }
        }
        return depth == 0 && !inString
    }

    /**
     * 读取 ACTIVE_TOKEN 并解析为 JSONObject；文件不存在或解析失败返回 null。
     * 这是判断「是否已登录」的唯一依据。
     */
    fun readActiveToken(): JSONObject? {
        val (code, raw) = execSu("cat ${shq(ACTIVE_TOKEN)} 2>/dev/null")
        if (code != 0) return null
        val txt = raw.trim()
        if (txt.isEmpty()) return null
        return safeRun("AccountVault.readActiveToken") { JSONObject(txt) }
    }

    private fun extractAccessToken(obj: JSONObject): String {
        // 新版 CLI（consumer 登录）把凭据包在 {"token":{...}} 里，旧版是扁平结构，两种都要认
        val src = obj.optJSONObject("token") ?: obj
        return src.optString("access_token")
            .ifBlank { src.optString("token") }
            .ifBlank { src.optString("refresh_token") }
    }

    private fun extractEmail(obj: JSONObject): String {
        val direct = obj.optString("id_token_email")
            .ifBlank { obj.optString("email") }
            .ifBlank { obj.optString("account") }
        if (direct.contains("@")) return direct
        val idToken = obj.optString("id_token")
        if (idToken.count { it == '.' } >= 2) {
            val fromJwt = runCatching {
                val payload = idToken.split('.')[1]
                val decoded = String(
                    Base64.decode(payload, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING),
                    Charsets.UTF_8,
                )
                JSONObject(decoded).optString("email")
            }.getOrDefault("")
            if (fromJwt.contains("@")) return fromJwt
        }
        return ""
    }

    /** 账号唯一标识：用「稳定身份」= 小写邮箱的哈希。绝不使用 access_token（它每次登录/刷新都会变）。 */
    private fun accountIdFromEmail(email: String): String? {
        val e = email.trim().lowercase()
        if (!e.contains("@")) return null
        return tokenHash("email:$e")
    }

    /** 当前激活 token 对应的账号 id（若未登录或损坏则返回 null）。以邮箱为准，取不到邮箱再退回 access_token 哈希。 */
    fun activeAccountId(): String? {
        val obj = readActiveToken() ?: return null
        val token = extractAccessToken(obj)
        if (token.isBlank()) return null
        val email = extractEmail(obj)
        return accountIdFromEmail(email) ?: tokenHash(token)
    }

    fun load(ctx: Context, purge: Boolean = true): List<SavedAccount> {
        val f = File(ctx.filesDir, "accounts.json")
        // accounts.json 不存在视为新装/重装，直接跳过对账，绝不清理 /data/local/tmp/agy/accounts 下的 .token
        if (!f.exists()) return emptyList()
        val raw: List<SavedAccount> = try {
            val arr = JSONArray(f.readText())
            buildList<SavedAccount> {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    if (id.isBlank()) continue
                    add(
                        SavedAccount(
                            id = id,
                            email = o.optString("email"),
                            displayName = o.optString("displayName"),
                            avatarUrl = o.optString("avatarUrl"),
                            avatarLocalPath = o.optString("avatarLocalPath"),
                            lastUsedAt = o.optLong("lastUsedAt", 0L),
                        ),
                    )
                }
            }
        } catch (e: Throwable) {
            val backupName = "accounts.json.corrupt-${System.currentTimeMillis()}"
            val backedUp = runCatching { f.renameTo(File(ctx.filesDir, backupName)) }.getOrDefault(false)
            val msg = "accounts.json 解析失败（已备份=$backedUp -> $backupName）：${e.message}"
            android.util.Log.w("agy", "[AccountVault.load] $msg", e)
            ErrorLogStore.record("AccountVault.load", msg)
            return emptyList()
        }

        // 迁移：按邮箱去重（保留 lastUsedAt 最新），并把旧 id（access 哈希）重算成 email 哈希。
        var migrated = false
        val seen = HashSet<String>()
        val cleaned = ArrayList<SavedAccount>()
        raw.sortedByDescending { it.lastUsedAt }.forEach { acc ->
            val key = acc.email.trim().lowercase().ifBlank { acc.id }
            if (!seen.add(key)) {
                migrated = true
                // 被合并掉的重复项：顺手删掉它的孤儿 token 文件
                runCatching { execSu("rm -f ${shq("$VAULT_DIR/${acc.id}.token")}") }
                return@forEach
            }
            var fixed = acc
            val newId = accountIdFromEmail(acc.email)
            if (newId != null && newId != acc.id) {
                migrated = true
                // 把旧 token 文件改名到新 id，保证以后按新 id 能切回/删除
                val oldTok = "$VAULT_DIR/${acc.id}.token"
                val newTok = "$VAULT_DIR/$newId.token"
                // 注意：这里不能用 java.io.File 判断。VAULT_DIR 在 /data/local/tmp/agy 下、属主 root:root 0600，
                // App 进程的 File.exists() 恒为 false，会导致只改元数据、token 文件不改名 → 该账号切不动。
                runCatching {
                    val probe = execSu(
                        "if [ -f ${shq(oldTok)} ] && [ ! -f ${shq(newTok)} ]; then " +
                            "mv -f ${shq(oldTok)} ${shq(newTok)} && echo MOVED; else echo SKIP; fi",
                    ).second
                    if (probe.contains("MOVED")) Unit
                }
                fixed = acc.copy(id = newId)
            }
            cleaned.add(fixed)
        }
        // 对账：VAULT_DIR 里未登记的 token 文件一律视为残留并删除。
        // 这类文件是历史 bug（root 目录用 java.io.File 判断失效）留下的，列表里看不到也删不掉。
        // syncActive 刚 cp 出新 token 还没写元数据，那条路径要传 purge=false。
        if (purge) runCatching { purgeOrphanTokens(cleaned) }

        if (migrated) runCatching { save(ctx, cleaned) }
        return cleaned
    }

    /**
     * 只清理 VAULT_DIR 下 mtime 早于 7 天且从未在 accounts.json 登记过的孤儿 .token 文件。
     * 注意：这些文件属主是 root:root 0600，App 身份读不到，必须走 execSu。
     */
    private fun purgeOrphanTokens(known: List<SavedAccount>) {
        val listed = runCatching {
            execSu("find ${shq(VAULT_DIR)} -maxdepth 1 -type f -name '*.token' -mtime +7 -exec basename {} \\; 2>/dev/null").second
        }.getOrDefault("")
        if (listed.isBlank()) return

        val knownIds = known.map { it.id }.toHashSet()
        val orphans = listed.lineSequence()
            .map { it.trim() }
            .filter { it.endsWith(".token") }
            .map { it.removeSuffix(".token") }
            .filter { it.isNotBlank() && it !in knownIds }
            .toList()
        if (orphans.isEmpty()) return

        // 已登录态（ACTIVE_TOKEN）对应的账号不能删，否则会把当前会话弄失效
        val activeId = runCatching { activeAccountId() }.getOrNull()
        orphans.filter { it != activeId }.forEach { id ->
            runCatching { execSu("rm -f ${shq("$VAULT_DIR/$id.token")}") }
        }
    }

    fun save(ctx: Context, list: List<SavedAccount>) {
        runCatching {
            val sorted = list.sortedByDescending { it.lastUsedAt }
            val arr = JSONArray()
            for (acc in sorted) {
                arr.put(
                    JSONObject().apply {
                        put("id", acc.id)
                        put("email", acc.email)
                        put("displayName", acc.displayName)
                        put("avatarUrl", acc.avatarUrl)
                        put("avatarLocalPath", acc.avatarLocalPath)
                        put("lastUsedAt", acc.lastUsedAt)
                    },
                )
            }
            File(ctx.filesDir, "accounts.json").let { AtomicFileWriter.writeText(it, arr.toString(2)) }
        }
    }

    private fun parseProxy(proxyUrl: String): Proxy? {
        val raw = proxyUrl.trim()
        if (raw.isEmpty()) return null
        return runCatching {
            val normalized = if (raw.contains("://")) raw else "http://$raw"
            val u = URI(normalized)
            val host = u.host ?: return null
            val port = if (u.port > 0) u.port else 7890
            Proxy(Proxy.Type.HTTP, InetSocketAddress(host, port))
        }.getOrNull()
    }

    private fun openConn(urlStr: String, proxyUrl: String): HttpURLConnection {
        val url = URL(urlStr)
        val proxy = parseProxy(proxyUrl)
        return ((if (proxy != null) url.openConnection(proxy) else url.openConnection()) as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
        }
    }

    /**
     * 登录成功后同步当前激活 token 到账号仓库：
     * - 计算 id = tokenHash(access_token)
     * - 拉取 Google userinfo（失败不影响落库）
     * - 拷贝 ACTIVE_TOKEN 到 VAULT_DIR/<id>.token (chmod 600)
     * - 下载头像到 <filesDir>/avatars/<id>.jpg
     * - 更新 accounts.json
     */
    fun syncActive(ctx: Context, proxyUrl: String = "", customDisplayName: String = ""): SavedAccount? {
        val obj = readActiveToken() ?: return null
        val access = extractAccessToken(obj)
        if (access.isBlank()) return null

        var email = extractEmail(obj)
        var displayName = customDisplayName.trim()
        var avatarUrl = ""

        // 拉取 Google userinfo（失败不影响落库）
        runCatching {
            val conn = openConn("https://www.googleapis.com/oauth2/v2/userinfo", proxyUrl)
            conn.requestMethod = "GET"
            conn.setRequestProperty("Authorization", "Bearer $access")
            if (conn.responseCode in 200..299) {
                val body = conn.inputStream.bufferedReader().readText()
                val info = JSONObject(body)
                if (email.isBlank()) email = info.optString("email")
                if (displayName.isBlank()) displayName = info.optString("name")
                avatarUrl = info.optString("picture")
            }
            conn.disconnect()
        }

        // 稳定主键：邮箱哈希；拿不到邮箱时退回 access 哈希（至少不至于崩）
        val id = accountIdFromEmail(email) ?: tokenHash(access)

        if (displayName.isBlank()) {
            displayName = email.substringBefore('@').ifBlank { "账号 $id" }
        }

        val vaultToken = "$VAULT_DIR/$id.token"
        val (cpCode, _) = execSu(
            "mkdir -p ${shq(VAULT_DIR)} && cp -f ${shq(ACTIVE_TOKEN)} ${shq(vaultToken)} && chmod 600 ${shq(vaultToken)}",
        )
        if (cpCode != 0) return null
        // 登录刚完成时 CLI 一般只写 unified 凭证、不写会话标记；缺标记 = 一小时后失效且不会续期
        ensureUnifiedSession()

        var avatarLocalPath = ""
        if (avatarUrl.isNotBlank()) {
            runCatching {
                val avatarsDir = File(ctx.filesDir, "avatars").apply { mkdirs() }
                val avatarFile = File(avatarsDir, "$id.jpg")
                val conn = openConn(avatarUrl, proxyUrl)
                if (conn.responseCode in 200..299) {
                    conn.inputStream.use { inp ->
                        avatarFile.outputStream().use { out -> inp.copyTo(out) }
                    }
                    if (avatarFile.length() > 0L) avatarLocalPath = avatarFile.absolutePath
                }
                conn.disconnect()
            }
        }

        val now = System.currentTimeMillis()
        // purge=false：此刻 <id>.token 刚 cp 出来，元数据还没落，不能让对账把它当残留删掉
        val existing = load(ctx, purge = false)
        // 按邮箱去重：同一账号永远只保留一条（保留最新一次 token / 头像 / 时间）。
        val prev = existing.firstOrNull { it.id == id }
            ?: existing.firstOrNull { it.email.isNotBlank() && email.isNotBlank() && it.email.equals(email, ignoreCase = true) }
        val saved = SavedAccount(
            id = id,
            email = email.ifBlank { prev?.email.orEmpty() },
            displayName = displayName.ifBlank { prev?.displayName.orEmpty() },
            avatarUrl = avatarUrl.ifBlank { prev?.avatarUrl.orEmpty() },
            avatarLocalPath = avatarLocalPath.ifBlank { prev?.avatarLocalPath.orEmpty() },
            lastUsedAt = now,
        )
        // 把同一邮箱的旧记录（含其旧 id 的 token 文件）一并清掉
        val stale = existing.filter {
            it.id != id && email.isNotBlank() && it.email.equals(email, ignoreCase = true)
        }
        stale.forEach { runCatching { execSu("rm -f ${shq("$VAULT_DIR/${it.id}.token")}") } }
        val updated = existing.filterNot { it.id == id }
            .filterNot { email.isNotBlank() && it.email.equals(email, ignoreCase = true) } + saved
        save(ctx, updated)
        return saved
    }

    /** 切换到指定账号：cp VAULT_DIR/<id>.token -> ACTIVE_TOKEN (chmod 600)，并刷新 lastUsedAt。 */
    fun switchTo(ctx: Context, id: String): Boolean {
        val vaultToken = "$VAULT_DIR/$id.token"
        val activeDir = File(ACTIVE_TOKEN).parent ?: "${HOME_DIR}/.gemini/antigravity-cli"
        val legacyActive = "$activeDir/antigravity-oauth-token"
        val unifiedSession = "$activeDir/antigravity-oauth-token-unified-session"
        val (code, _) = execSu(
            "mkdir -p ${shq(activeDir)} && [ -f ${shq(vaultToken)} ] && " +
                "cp -f ${shq(vaultToken)} ${shq(ACTIVE_TOKEN)} && " +
                "cp -f ${shq(vaultToken)} ${shq(legacyActive)} && " +
                "touch ${shq(unifiedSession)} && " +
                "chmod 600 ${shq(ACTIVE_TOKEN)} ${shq(legacyActive)} ${shq(unifiedSession)}",
        )
        if (code != 0) return false
        val now = System.currentTimeMillis()
        val updated = load(ctx).map { if (it.id == id) it.copy(lastUsedAt = now) else it }
        save(ctx, updated)
        return true
    }

    /** 每次发起新登录前必须调用，清除旧 active token，避免新登录复用旧凭证。 */
    /**
     * 发起新登录前清掉旧凭证，避免复用陈旧 token。
     *
     * **注意只删旧文件名**：新版 CLI 的凭证叫 `antigravity-oauth-token-unified`，
     * 如果连它一起删，就会出现「刚登录成功、再点一次登录就变回未登录」——
     * 实际是 App 自己把有效凭证删掉了。unified 由 CLI 在重新登录时自行覆盖。
     */
    fun prepareForNewLogin() {
        execSu(
            "rm -f ${shq("${HOME_DIR}/.gemini/antigravity-cli/antigravity-oauth-token")} " +
                "${shq(LEGACY_TOKEN)}",
        )
    }

    /**
     * 修正 token 文件属主与权限。
     * 免 root 模式下登录由 Shizuku(root) 执行，写出的 token 常是 root:root 0600，
     * App 身份随后读不到 → 表现为"登录了但会话建立不了"。这里 chown 回 App uid 并放宽到 600。
     */
    fun fixTokenPerms() {
        val ctx = AppCtx.get() ?: return
        fixPermsUnder(ctx, RuntimeEnv.agyRoot())
    }

    /** 把指定 agyRoot 下的 home 与 accounts 让回 App uid（跨环境同步后目标目录由 root 写出）。 */
    fun fixPermsUnder(ctx: Context, agyRoot: String) {
        val uid = runCatching {
            ctx.packageManager.getApplicationInfo(ctx.packageName, 0).uid
        }.getOrNull() ?: return
        val home = shq("$agyRoot/home")
        val vault = shq("$agyRoot/accounts")
        // 两个可能的文件名都要 chmod，避免新版本写出的 -unified 文件权限不对
        val activeUnified = shq("$agyRoot/home/.gemini/antigravity-cli/antigravity-oauth-token-unified")
        val active = shq("$agyRoot/home/.gemini/antigravity-cli/antigravity-oauth-token")
        val unifiedSession = shq("$agyRoot/home/.gemini/antigravity-cli/antigravity-oauth-token-unified-session")
        execSu(
            "chown -R $uid:$uid $home 2>/dev/null; chown -R $uid:$uid $vault 2>/dev/null; " +
                "chmod 600 $active 2>/dev/null; chmod 600 $activeUnified 2>/dev/null; " +
                "if [ -f $activeUnified ]; then if [ ! -f $unifiedSession ]; then : > $unifiedSession 2>/dev/null; fi; " +
                "chmod 600 $unifiedSession 2>/dev/null; fi; true",
        )
    }

    /** 删除账号：删 token 文件、头像与元数据；若删的是当前激活账号则同时清掉 ACTIVE_TOKEN。 */
    fun remove(ctx: Context, id: String): Boolean {
        val isActive = activeAccountId() == id
        val vaultToken = "$VAULT_DIR/$id.token"
        execSu("rm -f ${shq(vaultToken)}")
        if (isActive) {
            execSu("rm -f ${shq(ACTIVE_TOKEN)} ${shq(LEGACY_TOKEN)}")
        }
        val list = load(ctx)
        val target = list.firstOrNull { it.id == id }
        if (target?.avatarLocalPath?.isNotBlank() == true) {
            runCatching { File(target.avatarLocalPath).delete() }
        }
        runCatching { File(File(ctx.filesDir, "avatars"), "$id.jpg").delete() }
        save(ctx, list.filterNot { it.id == id })
        return isActive
    }

    /** 读取当前激活 Token 状态摘要（过期时间/有效性）。 */
    fun readTokenStatus(): String {
        val obj = readActiveToken() ?: return "未登录"
        val access = extractAccessToken(obj)
        if (access.isBlank()) return "Token 损坏"
        val expiryMs = readExpiryMs(obj)
        return if (expiryMs > 0L) {
            val leftMin = (expiryMs - System.currentTimeMillis()) / 60_000L
            if (leftMin > 0) "已登录 · 约 ${leftMin} 分钟后自动刷新" else "已登录 · 待刷新"
        } else {
            "已登录 · 凭证有效"
        }
    }

    /**
     * 读取凭据过期时间（毫秒）。兼容三种写法：
     * 旧的 `expiry_date`、`expires_at`（可能是秒），以及新版 CLI 的 ISO 字符串 `expiry`。
     */
    private fun readExpiryMs(obj: JSONObject): Long {
        val src = obj.optJSONObject("token") ?: obj
        src.optLong("expiry_date", 0L).takeIf { it > 0L }?.let { return it }
        src.optLong("expires_at", 0L)
            .takeIf { it > 0L }
            ?.let { return if (it < 100_000_000_000L) it * 1000L else it }
        val iso = src.optString("expiry")
        if (iso.isNotBlank()) {
            runCatching { return java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli() }
            runCatching { return java.time.Instant.parse(iso).toEpochMilli() }
        }
        return 0L
    }

    /**
     * 当前激活凭据文件缺失时，从 vault 里最近的一份复制回来。
     *
     * 背景：CLI 在 access_token 过期后可能直接把凭据文件删掉（实测 2026-12-14），
     * 于是 App 读到 null 就显示「未登录」，而 vault 里其实还留着带 refresh_token 的副本。
     * 复制回去之后 CLI 下次启动会自行用 refresh_token 续期。
     */
    fun restoreActiveTokenFromVault(): Boolean {
        if (java.io.File(ACTIVE_TOKEN).isFile) {
            ensureUnifiedSession()
            return false
        }
        val vaultDir = java.io.File(VAULT_DIR)
        val latest = vaultDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".token") }
            ?.maxByOrNull { it.lastModified() }
        if (latest == null) {
            ensureUnifiedSession()
            return false
        }
        val dir = ACTIVE_TOKEN.substringBeforeLast('/')
        val (code, _) = execSu(
            "mkdir -p ${shq(dir)} && cp -f ${shq(latest.absolutePath)} ${shq(ACTIVE_TOKEN)} && chmod 600 ${shq(ACTIVE_TOKEN)}",
        )
        ensureUnifiedSession()
        return code == 0
    }

    /** 一键检测 OAuth / Google API 连通性。 */
    fun testConnectivity(proxyUrl: String = ""): Pair<Boolean, String> {
        val t0 = System.currentTimeMillis()
        return runCatching {
            val url = URL("https://oauth2.googleapis.com/tokeninfo")
            val conn = if (proxyUrl.isNotBlank()) {
                val uri = URI(if (proxyUrl.contains("://")) proxyUrl else "http://$proxyUrl")
                val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress(uri.host, uri.port.takeIf { it > 0 } ?: 7890))
                url.openConnection(proxy) as HttpURLConnection
            } else {
                url.openConnection() as HttpURLConnection
            }
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            conn.requestMethod = "GET"
            val code = conn.responseCode
            conn.disconnect()
            val ms = System.currentTimeMillis() - t0
            (code in 200..499) to "连通正常 (HTTP $code, ${ms}ms)"
        }.getOrElse { e ->
            false to "连接失败: ${e.message ?: e.javaClass.simpleName}"
        }
    }
}
