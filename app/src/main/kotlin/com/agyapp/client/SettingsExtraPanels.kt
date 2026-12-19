package com.agyapp.client

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.slider.Slider
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 外观页扩展：正文/代码字号独立调节（COUI 原生 Group + 全宽 Slider）。
 */
@Composable
fun FontSizeAndOledCard() {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    Group(title = "字号精细调节") {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(text = "正文字号", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                Text(text = "${AppPrefs.bodyFontSp.toInt()} sp", kind = CouiTextKind.ItemValue, color = cs.accent)
            }
            Spacer(Modifier.height(10.dp))
            Slider(
                value = AppPrefs.bodyFontSp,
                onValueChange = { AppPrefs.updateBodyFontSp(ctx, it) },
                valueRange = 12f..22f,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Divider()
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(text = "代码字号", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                Text(text = "${String.format(Locale.US, "%.1f", AppPrefs.codeFontSp)} sp", kind = CouiTextKind.ItemValue, color = cs.accent)
            }
            Spacer(Modifier.height(10.dp))
            Slider(
                value = AppPrefs.codeFontSp,
                onValueChange = { AppPrefs.updateCodeFontSp(ctx, it) },
                valueRange = 10f..18f,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * OAuth 账号状态可视化 + Google 头像 + 一键检测连通性（COUI 原生 Group）。
 */
@Composable
fun AccountStatusAndPingCard(
    s: AgySession,
    /** 「添加新账号」的落点由宿主决定：设置页要同时把「Antigravity 登录」弹窗打开。 */
    onAddAccount: () -> Unit = { s.addNewAccount() },
    /** 「退出登录 / 删除」二次确认弹窗由宿主接管。 */
    onRequestDeleteAccount: (SavedAccount) -> Unit = { s.removeAccount(it.id) },
) {
    val cs = CouiTheme.colorScheme
    val isDark = androidx.compose.foundation.isSystemInDarkTheme()
    val ctx = LocalContext.current
    val savedAccounts = s.savedAccounts
    val activeAcc = savedAccounts.firstOrNull { it.id == s.activeAccountId } ?: savedAccounts.firstOrNull()
    var tokenStatus by remember(s.activeAccountId, savedAccounts.size) { mutableStateOf("正在读取凭证状态…") }
    var refreshing by remember { mutableStateOf(false) }
    var refreshHint by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        s.refreshAccounts()
    }
    LaunchedEffect(s.activeAccountId, savedAccounts.size) {
        tokenStatus = withContext(Dispatchers.IO) { AccountVault.readTokenStatus() }
    }

    Group(
        title = "账号管理",
        // 凭证失效时说明原因：原先这段文案在「工作区」页的账号块里，整合后移到这里
        footer = when (s.credentialState) {
            CredentialState.Expired ->
                "${s.credentialEmail.ifBlank { "当前账号" }} 的登录凭据已失效且无法自动续期，请重新登录。"
            CredentialState.Corrupt ->
                "${s.credentialEmail.ifBlank { "当前账号" }} 的凭据文件已损坏，请重新登录。"
            else -> null
        },
    ) {
        // 当前账号概览：头像走 icon 槽，状态走 trailing 的 ItemValue
        Item(
            icon = { AccountAvatar(account = activeAcc, size = 40.dp) },
            iconSize = 40.dp,
            title = {
                Text(
                    text = activeAcc?.displayName?.ifBlank { activeAcc.email } ?: "未登录 Google 账号",
                    kind = CouiTextKind.ItemTitle,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            summary = {
                Text(
                    text = tokenStatus,
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            trailing = {
                if (activeAcc != null) {
                    Text(
                        text = "退出登录",
                        kind = CouiTextKind.ItemValue,
                        color = ThemeTokens.danger(isDark),
                        modifier = Modifier
                            .clickable { onRequestDeleteAccount(activeAcc) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            },
        )

        Divider()
        // 立即刷新登录态：借 CLI 的一次真实请求把 access_token 换新（App 自身刷不了 OAuth）
        Item(
            icon = {
                Icon(
                    imageVector = CouiIcons.Outlined.CloudLink,
                    contentDescription = null,
                    tint = if (refreshing) cs.onSurfaceVariant else cs.accent,
                    modifier = Modifier.size(20.dp),
                )
            },
            iconSize = 20.dp,
            title = {
                Text(
                    text = if (refreshing) "正在刷新登录态…" else "立即刷新登录态",
                    kind = CouiTextKind.ItemTitle,
                    color = cs.onSurface,
                )
            },
            summary = {
                Text(
                    text = refreshHint
                        ?: "跑一次 CLI 请求换取新的 access_token；失败会给出原因",
                    kind = CouiTextKind.ItemSummary,
                    color = if (refreshHint != null)
                        (if (refreshHint!!.startsWith("刷新失败")) ThemeTokens.danger(isDark) else cs.accent)
                    else cs.onSurfaceVariant,
                )
            },
            trailing = {
                Text(
                    text = if (refreshing) "" else "刷新",
                    kind = CouiTextKind.ItemValue,
                    color = cs.accent,
                )
            },
            onClick = {
                if (!refreshing) {
                    refreshing = true
                    refreshHint = null
                    s.refreshLoginNow { msg ->
                        refreshing = false
                        refreshHint = msg
                        tokenStatus = AccountVault.readTokenStatus()
                    }
                }
            },
        )

        // 多账号切换列表（仅在有多个账号或非当前账号时展示，避免与顶部重复）
        if (savedAccounts.size > 1) {
            savedAccounts.forEach { acc ->
                val isActive = acc.id == s.activeAccountId || (s.activeAccountId == null && acc == activeAcc)
                Divider()
                Item(
                    icon = { AccountAvatar(account = acc, size = 32.dp) },
                    iconSize = 32.dp,
                    title = {
                        Text(
                            text = acc.displayName.ifBlank { acc.email.ifBlank { acc.id } },
                            kind = CouiTextKind.ItemTitle,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    summary = {
                        val cachedQuota = QuotaStore.cachedQuota(ctx, acc.id)
                        Column {
                            if (acc.email.isNotBlank() && acc.email != acc.displayName) {
                                Text(
                                    text = acc.email,
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = listOfNotNull(
                                    formatLastUsed(acc.lastUsedAt),
                                    cachedQuota.takeIf { it.isNotBlank() }?.let { "上次额度 $it" },
                                ).joinToString(" · "),
                                kind = CouiTextKind.GroupFooter,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isActive) {
                                Text(text = "当前", kind = CouiTextKind.ItemValue, color = ThemeTokens.success(isDark))
                                Spacer(Modifier.width(12.dp))
                            }
                            Text(
                                text = "删除",
                                kind = CouiTextKind.ItemValue,
                                color = ThemeTokens.danger(isDark),
                                modifier = Modifier
                                    .clickable { onRequestDeleteAccount(acc) }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }
                    },
                    onClick = { if (!isActive) s.switchAccount(acc.id) },
                    enabled = !isActive,
                )
            }
        }

        Divider()
        Item(
            title = { Text(text = "添加新账号", kind = CouiTextKind.ItemTitle, color = cs.accent) },
            summary = { Text(text = "保留当前账号并登录新 Google 账号", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
            trailing = {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier.size(20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.material3.Icon(
                        imageVector = com.itos.coui.icons.CouiIcons.Outlined.Next,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                    )
                }
            },
            onClick = onAddAccount,
        )
    }
}

/**
 * 定时任务（Cron）最近执行历史（COUI 原生 Group）。
 */
@Composable
fun CronHistoryCard() {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    var history by remember { mutableStateOf(CronHistoryStore.load(ctx)) }
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    Group(title = "最近执行历史（${history.size}）") {
        if (history.isEmpty()) {
            Item(
                title = { Text(text = "暂无定时任务触发记录", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
            )
        } else {
            history.take(10).forEachIndexed { idx, item ->
                if (idx > 0) Divider()
                Item(
                    title = {
                        Text(
                            text = "${fmt.format(Date(item.timestamp))} · ${item.taskName}",
                            kind = CouiTextKind.ItemTitle,
                            color = cs.onSurface,
                        )
                    },
                    summary = {
                        Text(
                            text = item.summary,
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
            Divider()
            Item(
                title = { Text(text = "清空执行历史", kind = CouiTextKind.ItemTitle, color = cs.accent) },
                onClick = {
                    CronHistoryStore.clear(ctx)
                    history = emptyList()
                },
            )
        }
    }
}

@Composable
fun RecentErrorsCard() {
    val cs = CouiTheme.colorScheme
    val isDark = androidx.compose.foundation.isSystemInDarkTheme()
    var entries by remember { mutableStateOf(ErrorLogStore.load()) }
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()) }

    // 与其他设置块保持一致：标题走 Group、内容走 Item/Divider。
    // 此前这里自绘了背景、标题与内边距，与上面的「安全拦截审计日志」视觉不统一。
    Group(title = "最近错误（${entries.size}/50）") {
        if (entries.isEmpty()) {
            Item(
                title = {
                    Text(
                        text = "暂无异常记录",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                    )
                },
            )
        } else {
            entries.take(20).forEachIndexed { idx, e ->
                if (idx > 0) Divider()
                Item(
                    title = {
                        Text(
                            text = "${fmt.format(Date(e.timestamp))}  [${e.tag}]",
                            kind = CouiTextKind.ItemTitle,
                            color = ThemeTokens.warning(isDark),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    summary = {
                        Text(
                            text = e.message,
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }
        Divider()
        Item(
            title = { Text(text = "刷新", kind = CouiTextKind.ItemTitle, color = cs.accent) },
            trailing = {
                if (entries.isNotEmpty()) {
                    Text(
                        text = "清空",
                        kind = CouiTextKind.ItemValue,
                        color = ThemeTokens.danger(isDark),
                        modifier = Modifier
                            .clickable {
                                ErrorLogStore.clear()
                                entries = emptyList()
                            }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
            },
            onClick = { entries = ErrorLogStore.load() },
        )
    }
}

/**
 * 进程体检与手动清理（COUI 原生 Group/Item，不做定时任务、不做常驻服务）。
 */
@Composable
fun ProcessHealthCard() {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    val isDark = androidx.compose.foundation.isSystemInDarkTheme()
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<PtyProcessInfo>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var resultHint by remember { mutableStateOf<String?>(null) }

    fun reload() {
        loading = true
        scope.launch {
            list = withContext(Dispatchers.IO) { PtyJanitor.inspect(ctx) }
            loading = false
        }
    }

    LaunchedEffect(Unit) { reload() }

    val staleCount = list.count { it.stale }
    Group(
        title = "进程体检",
        footer = "相关进程 ${list.size} 个 · 失效 ${staleCount} 个",
    ) {
        if (loading) {
            Item(
                title = { Text(text = "正在扫描 PTY / CLI 进程…", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
            )
        } else if (list.isEmpty()) {
            Item(
                title = { Text(text = "当前无残留 PTY / CLI 进程", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
            )
        } else {
            list.take(12).forEachIndexed { idx, p ->
                if (idx > 0) Divider()
                val mins = p.ageSec / 60
                val ageStr = if (mins >= 60) "${mins / 60}小时${mins % 60}分" else "${mins}分${p.ageSec % 60}秒"
                Item(
                    title = {
                        Text(
                            text = "PID ${p.pid} · 运行 $ageStr" + if (p.stale) " · 失效" else "",
                            kind = CouiTextKind.ItemTitle,
                            color = if (p.stale) ThemeTokens.danger(isDark) else cs.onSurface,
                        )
                    },
                    summary = {
                        Text(
                            text = if (p.staleReason.isNotEmpty()) "${p.staleReason} | ${p.cmdline}" else p.cmdline,
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }
        resultHint?.let { hint ->
            Divider()
            Item(
                title = { Text(text = hint, kind = CouiTextKind.ItemSummary, color = cs.accent) },
            )
        }
        Divider()
        Item(
            title = {
                Text(
                    text = "清理失效进程",
                    kind = CouiTextKind.ItemTitle,
                    color = if (staleCount > 0) cs.onSurface else cs.onSurfaceVariant,
                )
            },
            summary = {
                Text(
                    text = if (staleCount > 0) "$staleCount 个失效进程，仅清理 PTY/孤儿，不影响正常 ACP"
                    else "当前没有失效进程，仅清理 PTY/孤儿，不影响正常 ACP",
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurfaceVariant,
                )
            },
            onClick = {
                scope.launch {
                    val res = withContext(Dispatchers.IO) {
                        val regKilled = PtyJanitor.cleanRegistry(ctx)
                        val staleRes = PtyJanitor.cleanStale(ctx)
                        regKilled + staleRes.killed.size
                    }
                    resultHint = if (res > 0) "已清理 $res 个失效进程" else "无需清理，当前无失效进程"
                    reload()
                }
            },
        )
        Divider()
        Item(
            title = { Text(text = "重新扫描", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
            onClick = { reload() },
        )
    }
}
