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
fun AccountStatusAndPingCard(s: AgySession) {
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

    Group(title = "账号与多账号管理") {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AccountAvatar(account = activeAcc, size = 42.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = activeAcc?.displayName?.ifBlank { activeAcc.email } ?: "未登录 Google 账号",
                        kind = CouiTextKind.ItemTitle,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = tokenStatus,
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (savedAccounts.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "已保存账号（${savedAccounts.size}）· 点击切换",
                        kind = CouiTextKind.GroupFooter,
                        color = cs.onSurfaceVariant,
                    )
                    savedAccounts.forEach { acc ->
                        val isActive = acc.id == s.activeAccountId
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (isActive) cs.accent.copy(alpha = 0.12f) else cs.background,
                                    androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                                )
                                .clickable(enabled = !isActive) { s.switchAccount(acc.id) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            AccountAvatar(account = acc, size = 32.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = acc.displayName.ifBlank { acc.email.ifBlank { acc.id } },
                                    kind = CouiTextKind.ItemTitle,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (acc.email.isNotBlank() && acc.displayName.isNotBlank() && acc.email != acc.displayName) {
                                    Text(
                                        text = acc.email,
                                        kind = CouiTextKind.GroupFooter,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (isActive) {
                                Text(
                                    text = "当前",
                                    kind = CouiTextKind.GroupFooter,
                                    color = ThemeTokens.success(isDark),
                                )
                            } else {
                                Text(
                                    text = "删除",
                                    kind = CouiTextKind.GroupFooter,
                                    color = ThemeTokens.danger(isDark),
                                    modifier = Modifier
                                        .clickable { s.removeAccount(acc.id) }
                                        .padding(horizontal = 6.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    text = "+ 添加新账号",
                    style = CouiButtonStyle.Primary,
                    onClick = { s.addNewAccount() },
                    modifier = Modifier.weight(1f),
                )
                Button(
                    text = "同步当前账号",
                    style = CouiButtonStyle.Secondary,
                    onClick = { s.saveAsAccount("") },
                    modifier = Modifier.weight(1f),
                )
            }

            pingResult?.let {
                Text(text = it, kind = CouiTextKind.GroupFooter, color = cs.accent)
            }
            Button(
                text = if (pinging) "正在检测连通性…" else "一键检测 OAuth 连通性",
                style = CouiButtonStyle.Secondary,
                enabled = !pinging,
                onClick = {
                    pinging = true
                    scope.launch {
                        val (_, msg) = withContext(Dispatchers.IO) {
                            AccountVault.testConnectivity(s.proxyUrl)
                        }
                        pingResult = msg
                        pinging = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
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
