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
    const val ACTIVE_TOKEN = "/data/local/tmp/agy/home/.gemini/antigravity-cli/antigravity-oauth-token"
    private const val LEGACY_TOKEN = "/data/local/tmp/agy/home/.gemini/antigravity-oauth-token"
    const val VAULT_DIR = "/data/local/tmp/agy/accounts"

    private fun shq(s: String): String = "'" + s.replace("'", "'\"'\"'") + "'"

    private fun execSu(cmd: String): Pair<Int, String> = safeRun("AccountVault.execSu") {
        val p = ProcessBuilder("/system/bin/su", "-c", cmd)
            .redirectErrorStream(true)
            .start()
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
        return obj.optString("access_token")
            .ifBlank { obj.optString("token") }
            .ifBlank { obj.optString("refresh_token") }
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

    /** 当前激活 token 对应的账号 id（若未登录或损坏则返回 null）。 */
    fun activeAccountId(): String? {
        val obj = readActiveToken() ?: return null
        val token = extractAccessToken(obj)
        if (token.isBlank()) return null
        return tokenHash(token)
    }

    fun load(ctx: Context): List<SavedAccount> {
        val f = File(ctx.filesDir, "accounts.json")
        if (!f.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(f.readText())
            buildList {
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
            }.sortedByDescending { it.lastUsedAt }
        }.getOrDefault(emptyList())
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
            File(ctx.filesDir, "accounts.json").writeText(arr.toString(2))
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

        val id = tokenHash(access)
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

        if (displayName.isBlank()) {
            displayName = email.substringBefore('@').ifBlank { "账号 $id" }
        }

        val vaultToken = "$VAULT_DIR/$id.token"
        val (cpCode, _) = execSu(
            "mkdir -p ${shq(VAULT_DIR)} && cp -f ${shq(ACTIVE_TOKEN)} ${shq(vaultToken)} && chmod 600 ${shq(vaultToken)}",
        )
        if (cpCode != 0) return null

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
        val existing = load(ctx)
        val prev = existing.firstOrNull { it.id == id }
        val saved = SavedAccount(
            id = id,
            email = email.ifBlank { prev?.email.orEmpty() },
            displayName = displayName.ifBlank { prev?.displayName.orEmpty() },
            avatarUrl = avatarUrl.ifBlank { prev?.avatarUrl.orEmpty() },
            avatarLocalPath = avatarLocalPath.ifBlank { prev?.avatarLocalPath.orEmpty() },
            lastUsedAt = now,
        )
        val updated = existing.filterNot { it.id == id } + saved
        save(ctx, updated)
        return saved
    }

    /** 切换到指定账号：cp VAULT_DIR/<id>.token -> ACTIVE_TOKEN (chmod 600)，并刷新 lastUsedAt。 */
    fun switchTo(ctx: Context, id: String): Boolean {
        val vaultToken = "$VAULT_DIR/$id.token"
        val activeDir = File(ACTIVE_TOKEN).parent ?: "/data/local/tmp/agy/home/.gemini/antigravity-cli"
        val (code, _) = execSu(
            "mkdir -p ${shq(activeDir)} && [ -f ${shq(vaultToken)} ] && " +
                "cp -f ${shq(vaultToken)} ${shq(ACTIVE_TOKEN)} && chmod 600 ${shq(ACTIVE_TOKEN)}",
        )
        if (code != 0) return false
        val now = System.currentTimeMillis()
        val updated = load(ctx).map { if (it.id == id) it.copy(lastUsedAt = now) else it }
        save(ctx, updated)
        return true
    }

    /** 每次发起新登录前必须调用，清除旧 active token，避免新登录复用旧凭证。 */
    fun prepareForNewLogin() {
        execSu("rm -f ${shq(ACTIVE_TOKEN)} ${shq(LEGACY_TOKEN)}")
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
        val expiryMs = obj.optLong("expiry_date", 0L)
            .takeIf { it > 0L }
            ?: (obj.optLong("expires_at", 0L) * 1000L).takeIf { it > 0L }
            ?: 0L
        return if (expiryMs > 0L) {
            val leftMin = (expiryMs - System.currentTimeMillis()) / 60_000L
            if (leftMin > 0) "已登录 · 约 ${leftMin} 分钟后自动刷新" else "已登录 · 待刷新"
        } else {
            "已登录 · 凭证有效"
        }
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
