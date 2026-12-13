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
) {
    val cs = CouiTheme.colorScheme
    val isDark = androidx.compose.foundation.isSystemInDarkTheme()
    val scope = rememberCoroutineScope()
    val savedAccounts = s.savedAccounts
    val activeAcc = savedAccounts.firstOrNull { it.id == s.activeAccountId } ?: savedAccounts.firstOrNull()
    var tokenStatus by remember(s.activeAccountId, savedAccounts.size) { mutableStateOf("正在读取凭证状态…") }
    var pingResult by remember { mutableStateOf<String?>(null) }
    var pinging by remember { mutableStateOf(false) }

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
                            .clickable { s.removeAccount(activeAcc.id) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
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
                    summary = if (acc.email.isNotBlank() && acc.email != acc.displayName) {
                        { Text(text = acc.email, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    } else null,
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
                                    .clickable { s.removeAccount(acc.id) }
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
        Divider()
        Item(
            title = { Text(text = "同步当前账号", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
            summary = { Text(text = "将本机当前凭据写入多账号列表", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
            onClick = { s.saveAsAccount("") },
        )
        Divider()
        Item(
            title = { Text(text = "检测 OAuth 连通性", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
            summary = {
                Text(
                    text = if (pinging) "正在检测连通性…" else (pingResult ?: "测试与 Google OAuth 的网络连通性"),
                    kind = CouiTextKind.ItemSummary,
                    color = if (pingResult != null) cs.accent else cs.onSurfaceVariant,
                )
            },
            onClick = {
                if (!pinging) {
                    pinging = true
                    scope.launch {
                        val (_, msg) = withContext(Dispatchers.IO) {
                            AccountVault.testConnectivity(s.proxyUrl)
                        }
                        pingResult = msg
                        pinging = false
                    }
                }
            },
        )
    }
}

/**
 * 安全拦截审计日志（COUI 原生 Group）。
 */
@Composable
fun SecurityAuditCard() {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    var logs by remember { mutableStateOf(SecurityAuditStore.load(ctx)) }
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()) }

    Group(title = "安全拦截审计日志（${logs.size}）") {
        if (logs.isEmpty()) {
            Item(
                title = { Text(text = "暂无安全拦截记录", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
            )
        } else {
            logs.take(15).forEachIndexed { idx, entry ->
                if (idx > 0) Divider()
                Item(
                    title = {
                        Text(
                            text = "${fmt.format(Date(entry.timestamp))} · ${entry.type}",
                            kind = CouiTextKind.ItemTitle,
                            color = cs.onSurface,
                        )
                    },
                    summary = {
                        Text(
                            text = entry.detail,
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
                title = { Text(text = "清空审计日志", kind = CouiTextKind.ItemTitle, color = cs.accent) },
                onClick = {
                    SecurityAuditStore.clear(ctx)
                    logs = emptyList()
                },
            )
        }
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

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(cs.surface, androidx.compose.foundation.shape.RoundedCornerShape(ThemeTokens.radii.chip))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "最近错误（${entries.size}/50）",
                kind = CouiTextKind.ItemTitle,
                color = cs.onSurface,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "刷新",
                    kind = CouiTextKind.ItemSummary,
                    color = cs.accent,
                    modifier = Modifier.clickable { entries = ErrorLogStore.load() },
                )
                if (entries.isNotEmpty()) {
                    Text(
                        text = "清空",
                        kind = CouiTextKind.ItemSummary,
                        color = ThemeTokens.danger(isDark),
                        modifier = Modifier.clickable {
                            ErrorLogStore.clear()
                            entries = emptyList()
                        },
                    )
                }
            }
        }
        if (entries.isEmpty()) {
            Text(
                text = "暂无异常记录",
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurfaceVariant,
            )
        } else {
            entries.take(20).forEach { e ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(cs.background, androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "${fmt.format(Date(e.timestamp))}  [${e.tag}]",
                        kind = CouiTextKind.GroupFooter,
                        color = ThemeTokens.warning(isDark),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = e.message,
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
