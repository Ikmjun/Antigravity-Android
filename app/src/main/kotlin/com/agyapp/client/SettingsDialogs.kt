package com.agyapp.client

import com.itos.coui.shape.CouiShape
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiSingleChoiceItem
import com.itos.coui.dialog.Dialog
import com.itos.coui.dialog.InputDialog
import com.itos.coui.dialog.SingleChoiceDialog
import com.itos.coui.progressbar.ConicGlowProgressBar
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.layout.Scaffold
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.segmentbutton.SegmentedControl
import com.itos.coui.slider.Slider
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.textfield.UnderlinedTextField
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.TopAppBar
import com.itos.coui.topappbar.TopAppBarButton
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 设置页所有对话框/二次确认的开关。
 * 跟 ChatOverlayState 一个思路：这些开关原来平铺在 SettingsScreen 里，
 * 打开一个「删除账号」确认框也会把整页设置列表一起重组。
 */
internal class SettingsDialogState {
    var showChangelog by mutableStateOf(false)
    var newAccount by mutableStateOf(false)
    var deleteAccountTarget by mutableStateOf<SavedAccount?>(null)
    var pendingDeleteFlow by mutableStateOf<Int?>(null)
    var pendingDeleteWorkspace by mutableStateOf<String?>(null)
    var pendingDeleteMcp by mutableStateOf<String?>(null)
    var pendingCleanServer by mutableStateOf(false)
    var showLoginDialog by mutableStateOf(false)
    var newMcp by mutableStateOf(false)
    var newWorkspace by mutableStateOf(false)
    var editProxy by mutableStateOf(false)
    var pickModelDialog by mutableStateOf(false)
    var editOrchestrator by mutableStateOf(false)
    var newMemory by mutableStateOf(false)
    var editMemoryFile by mutableStateOf(false)
    var editMemoryBudget by mutableStateOf(false)

    /** 记忆开关：关了就完全不注入。 */
    fun toggleMemoryEnabled(session: AgySession) {
        session.applyMemoryEnabled(!session.memoryEnabled)
    }
    var newPersona by mutableStateOf(false)
    var newCron by mutableStateOf(false)
    var logPreview by mutableStateOf<String?>(null)
}

/** 设置页的对话框群：更新日志、模型选择、账号登录/删除、MCP、工作区、代理、编排器、记忆、人格、定时、日志预览 */
@Composable
internal fun SettingsDialogHost(
    s: AgySession,
    ctx: Context,
    state: SettingsDialogState,
) {
    val cs = CouiTheme.colorScheme

            if (state.showChangelog) {
                ChangelogDialog(s = s, onDismiss = { state.showChangelog = false })
            }

            if (state.pickModelDialog) {
                val choices = remember(s.models.toList(), s.model) {
                    (if (s.models.isNotEmpty()) s.models.toList() else listOf(s.model))
                        .filter { it.isNotBlank() }
                        .distinct()
                        .map { CouiSingleChoiceItem(it, it.removePrefix("gemini-4-").removePrefix("gemini-")) }
                }
                if (choices.isNotEmpty()) {
                    SingleChoiceDialog(
                        visible = true,
                        title = "选择模型",
                        items = choices,
                        selectedValue = s.model,
                        onItemSelected = { id ->
                            s.pickModel(id)
                            state.pickModelDialog = false
                        },
                        onDismissRequest = { state.pickModelDialog = false },
                    )
                }
            }

            if (s.showMigrateWarning) {
                Dialog(
                    onDismissRequest = { s.dismissMigrateWarning() },
                    title = "一次性迁移提醒",
                    message = "仅用于一次性迁移，之后不要与 FoldAgy 共用同一 token（refresh token 旋转会导致互踢或写坏 JSON）；确定后请让 FoldAgy 重新登录。",
                    confirmAction = CouiDialogAction(
                        text = "我知道了",
                        style = CouiButtonStyle.Primary,
                        onClick = { s.dismissMigrateWarning() },
                    ),
                )
            }

            if (state.editProxy) {
                val proxyState = rememberTextFieldState(s.proxyUrl)
                InputDialog(
                    state = proxyState,
                    onDismissRequest = { state.editProxy = false },
                    title = "设置代理地址",
                    placeholder = "例如 http://127.0.0.1:7890（留空关闭）",
                    dismissAction = CouiDialogAction("取消", onClick = { state.editProxy = false }),
                    confirmAction = CouiDialogAction(
                        text = "保存",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            s.updateCliSettings(proxyUrl = proxyState.text.toString().trim())
                            state.editProxy = false
                        },
                    ),
                )
            }

            if (state.editOrchestrator) {
                val orchState = rememberTextFieldState(
                    if (s.orchestratorPlanner.isNotBlank() || s.orchestratorExecutor.isNotBlank())
                        "${s.orchestratorPlanner},${s.orchestratorExecutor}" else "",
                )
                InputDialog(
                    state = orchState,
                    onDismissRequest = { state.editOrchestrator = false },
                    title = "双模型编排",
                    placeholder = "格式：规划模型,执行模型（留空恢复单模型）",
                    dismissAction = CouiDialogAction("取消", onClick = { state.editOrchestrator = false }),
                    confirmAction = CouiDialogAction(
                        text = "保存",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            val parts = orchState.text.toString().split(",").map { it.trim() }
                            s.updateCliSettings(
                                orchestratorPlanner = parts.getOrNull(0).orEmpty(),
                                orchestratorExecutor = parts.getOrNull(1).orEmpty(),
                            )
                            state.editOrchestrator = false
                        },
                    ),
                )
            }

            if (state.newMemory) {
                val memState = rememberTextFieldState()
                InputDialog(
                    state = memState,
                    onDismissRequest = { state.newMemory = false },
                    title = "新增长期记忆",
                    placeholder = "输入需要助手长期记住的偏好或背景",
                    dismissAction = CouiDialogAction("取消", onClick = { state.newMemory = false }),
                    confirmAction = CouiDialogAction(
                        text = "添加",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            val content = memState.text.toString().trim()
                            if (content.isNotEmpty()) s.addMemory(content)
                            state.newMemory = false
                        },
                    ),
                )
            }

            if (state.editMemoryBudget) {
                val budgetState = rememberTextFieldState(s.memoryBudget.toString())
                InputDialog(
                    state = budgetState,
                    onDismissRequest = { state.editMemoryBudget = false },
                    title = "注入字数上限",
                    placeholder = "例如 8000（范围 ${MemoryStore.MIN_BUDGET_CHARS}–${MemoryStore.MAX_BUDGET_CHARS}）",
                    dismissAction = CouiDialogAction("取消", onClick = { state.editMemoryBudget = false }),
                    confirmAction = CouiDialogAction(
                        text = "保存",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            budgetState.text.toString().trim().toIntOrNull()?.let { s.applyMemoryBudget(it) }
                            state.editMemoryBudget = false
                        },
                    ),
                )
            }

            if (state.editMemoryFile) {
                // 整份 Markdown 直接可编辑：预览与修改是同一个界面
                MemoryEditorDialog(
                    initial = s.memoryText,
                    onDismiss = { state.editMemoryFile = false },
                    onSave = { text ->
                        s.saveMemoryText(text)
                        state.editMemoryFile = false
                    },
                )
            }

            if (state.newCron) {
                val cronState = rememberTextFieldState("0 9 * * * | 总结今日待办")
                InputDialog(
                    state = cronState,
                    onDismissRequest = { state.newCron = false },
                    title = "新增定时任务",
                    placeholder = "格式：Cron表达式 | 任务指令",
                    dismissAction = CouiDialogAction("取消", onClick = { state.newCron = false }),
                    confirmAction = CouiDialogAction(
                        text = "添加",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            val raw = cronState.text.toString().trim()
                            val idx = raw.indexOf("|")
                            if (idx > 0) {
                                val sched = raw.substring(0, idx).trim()
                                val prompt = raw.substring(idx + 1).trim()
                                if (sched.isNotEmpty() && prompt.isNotEmpty()) s.addCronTask(sched, prompt)
                            }
                            state.newCron = false
                        },
                    ),
                )
            }

            state.logPreview?.let { text ->
                val clipLogs = androidx.compose.ui.platform.LocalClipboardManager.current
                Dialog(
                    onDismissRequest = { state.logPreview = null },
                    title = "诊断日志（最近 80 行）",
                    // 只能看不能带走，加一颗复制全部（贴给别人排查时用得上）
                    neutralAction = CouiDialogAction(
                        text = "复制全部",
                        onClick = {
                            clipLogs.setText(androidx.compose.ui.text.AnnotatedString(text))
                            android.widget.Toast.makeText(ctx, "日志已复制", android.widget.Toast.LENGTH_SHORT).show()
                        },
                    ),
                    confirmAction = CouiDialogAction("关闭", style = CouiButtonStyle.Primary, onClick = { state.logPreview = null }),
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                    ) {
                        androidx.compose.material3.Text(
                            text = text.take(6000),
                            color = cs.onSurface,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                        )
                    }
                }
            }

            if (state.newPersona) {
                val personaState = rememberTextFieldState()
                InputDialog(
                    state = personaState,
                    onDismissRequest = { state.newPersona = false },
                    title = "新增自定义角色",
                    placeholder = "角色名 | 提示词",
                    dismissAction = CouiDialogAction("取消", onClick = { state.newPersona = false }),
                    confirmAction = CouiDialogAction(
                        text = "添加",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            val raw = personaState.text.toString().trim()
                            val sepIdx = raw.indexOf('|').let { if (it >= 0) it else raw.indexOf('｜') }
                            if (sepIdx > 0) {
                                val name = raw.substring(0, sepIdx).trim()
                                val prompt = raw.substring(sepIdx + 1).trim()
                                if (name.isNotEmpty() && prompt.isNotEmpty()) {
                                    s.addPersona(name, prompt)
                                }
                            }
                            state.newPersona = false
                        },
                    ),
                )
            }

            if (state.newAccount) {
                val accState = rememberTextFieldState()
                InputDialog(
                    state = accState,
                    onDismissRequest = { state.newAccount = false },
                    title = "另存当前凭据为账号",
                    placeholder = "输入账号备注名",
                    dismissAction = CouiDialogAction("取消", onClick = { state.newAccount = false }),
                    confirmAction = CouiDialogAction(
                        text = "保存",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            val name = accState.text.toString().trim()
                            if (name.isNotEmpty()) s.saveAsAccount(name)
                            state.newAccount = false
                        },
                    ),
                )
            }

            if (state.newMcp) {
                McpDialog(
                    onCancel = { state.newMcp = false },
                    onConfirm = { name, url -> s.mcpAdd(name, url); state.newMcp = false },
                )
            }

            if (state.newWorkspace) {
                WorkspaceDialog(
                    onCancel = { state.newWorkspace = false },
                    onConfirm = { label, host -> s.addWorkspace(label, host); state.newWorkspace = false },
                )
            }

            if (state.showLoginDialog) {
                var codeText by remember { mutableStateOf("") }
                // 登录成功 → 自动收起弹窗（失败时保留，让用户看到原因并重试）
                LaunchedEffect(s.oauthResult) {
                    if (s.oauthResult == "登录成功") {
                        kotlinx.coroutines.delay(600)
                        state.showLoginDialog = false
                        s.oauthResult = ""
                    }
                }
                val clip = androidx.compose.ui.platform.LocalClipboardManager.current
                Dialog(
                    onDismissRequest = { state.showLoginDialog = false },
                    title = "Antigravity 登录",
                    dismissAction = CouiDialogAction("关闭", onClick = { state.showLoginDialog = false }),
                    confirmAction = CouiDialogAction(
                        // 提交期间置灰并改文案，避免重复点
                        text = if (s.oauthSubmitting) "登录中…" else "提交授权码",
                        style = CouiButtonStyle.Primary,
                        enabled = !s.oauthSubmitting,
                        onClick = {
                            val code = codeText.trim()
                            // 关键：提交后**不要关弹窗**。关掉就什么都看不到，
                            // 用户不知道在等什么、成功没有。这里保持打开、显示转圈，
                            // 成功后由下面的 LaunchedEffect 自动关闭。
                            if (code.isNotEmpty()) s.submitOAuthCode(code)
                        },
                    ),
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            text = if (s.oauthUrl.isNotEmpty()) "打开登录页" else "正在获取登录链接…",
                            style = CouiButtonStyle.Primary,
                            enabled = s.oauthUrl.isNotEmpty(),
                            onClick = {
                                runCatching {
                                    ctx.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(s.oauthUrl))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            UnderlinedTextField(
                                modifier = Modifier.weight(1f),
                                value = codeText,
                                onValueChange = { codeText = it },
                                placeholder = "粘贴 Google 授权码",
                                clearable = codeText.isNotEmpty(),
                            )
                            Button(
                                text = "粘贴",
                                onClick = {
                                    val pasted = runCatching { clip.getText()?.text.orEmpty() }.getOrDefault("")
                                    if (pasted.isNotBlank()) codeText = pasted.trim()
                                },
                            )
                        }
                        when {
                            s.oauthSubmitting -> Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                androidx.compose.material3.CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 1.6.dp,
                                    color = cs.accent,
                                )
                                Text(
                                    text = "正在登录，请稍候…",
                                    kind = CouiTextKind.GroupFooter,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                            s.oauthResult.isNotBlank() -> Text(
                                text = s.oauthResult,
                                kind = CouiTextKind.GroupFooter,
                                color = if (s.oauthResult == "登录成功") cs.accent else CouiDestructive,
                            )
                            s.initLog.isNotBlank() -> Text(
                                text = s.initLog,
                                kind = CouiTextKind.GroupFooter,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            state.pendingDeleteFlow?.let { idx ->
                val name = s.savedFlows.getOrNull(idx)?.first ?: "该脚本"
                Dialog(
                    onDismissRequest = { state.pendingDeleteFlow = null },
                    title = "删除录制脚本",
                    dismissAction = CouiDialogAction("取消", onClick = { state.pendingDeleteFlow = null }),
                    confirmAction = CouiDialogAction(
                        text = "删除",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            s.deleteSavedFlow(idx)
                            state.pendingDeleteFlow = null
                        },
                    ),
                ) {
                    Text(
                        text = "确定删除「$name」吗？删除后无法恢复。",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
            }

            state.pendingDeleteWorkspace?.let { host ->
                Dialog(
                    onDismissRequest = { state.pendingDeleteWorkspace = null },
                    title = "删除自定义工作区",
                    dismissAction = CouiDialogAction("取消", onClick = { state.pendingDeleteWorkspace = null }),
                    confirmAction = CouiDialogAction(
                        text = "删除",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            s.removeWorkspace(host)
                            state.pendingDeleteWorkspace = null
                        },
                    ),
                ) {
                    Text(
                        text = "只从列表移除该工作区，磁盘上的文件不会删除。\n\n$host",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
            }

            state.pendingDeleteMcp?.let { mcp ->
                Dialog(
                    onDismissRequest = { state.pendingDeleteMcp = null },
                    title = "移除 MCP 服务",
                    dismissAction = CouiDialogAction("取消", onClick = { state.pendingDeleteMcp = null }),
                    confirmAction = CouiDialogAction(
                        text = "移除",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            s.mcpRemove(mcp)
                            s.refreshExtras()
                            state.pendingDeleteMcp = null
                        },
                    ),
                ) {
                    Text(
                        text = "确定移除「$mcp」吗？",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
            }

            if (state.pendingCleanServer) {
                Dialog(
                    onDismissRequest = { state.pendingCleanServer = false },
                    title = "清理服务端会话",
                    dismissAction = CouiDialogAction("取消", onClick = { state.pendingCleanServer = false }),
                    confirmAction = CouiDialogAction(
                        text = "清理",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            s.cleanServerSessions()
                            state.pendingCleanServer = false
                        },
                    ),
                ) {
                    Text(
                        text = "将删除服务端保存的会话记录（本机历史保留），确定继续？",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
            }

            state.deleteAccountTarget?.let { acc ->
                val label = acc.email.ifBlank { acc.displayName.ifBlank { acc.id } }
                Dialog(
                    onDismissRequest = { state.deleteAccountTarget = null },
                    title = "删除已保存账号",
                    dismissAction = CouiDialogAction("取消", onClick = { state.deleteAccountTarget = null }),
                    confirmAction = CouiDialogAction(
                        text = "删除",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            s.removeAccount(acc.id)
                            state.deleteAccountTarget = null
                        },
                    ),
                ) {
                    Text(
                        text = "确定删除账号 $label 吗？若删除的是当前激活账号，登录状态将变为未登录。",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
            }
}

/**
 * 记忆文件编辑器。
 *
 * 直接编辑整份 MEMORY.md：既能看全貌，也能改任何一段。
 * 比"一条条列表 + 删除按钮"强的地方在于，用户可以把相关内容自己归到
 * `# 核心记忆` 或 `## 自动记录` 下面，而不是被程序切成互不相干的碎句。
 */
@Composable
private fun MemoryEditorDialog(
    initial: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val state = rememberTextFieldState(initial)
    val text = state.text.toString()
    val coreLen = run {
        // 简单统计：核心区标题之后到下一个一级标题之前的字符数
        val idx = text.indexOf("# 核心记忆")
        if (idx < 0) 0 else {
            val rest = text.substring(idx)
            val end = rest.drop(1).indexOf("\n# ").let { if (it < 0) rest.length else it + 1 }
            rest.take(end).length
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        title = "记忆文件",
        dismissAction = CouiDialogAction("取消", onClick = onDismiss),
        confirmAction = CouiDialogAction("保存", style = CouiButtonStyle.Primary, onClick = {
            onSave(text)
        }),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        ) {
            Text(
                text = "${text.length} 字 · 核心区 $coreLen 字",
                kind = CouiTextKind.GroupFooter,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp),
            )
            androidx.compose.foundation.text.BasicTextField(
                value = text,
                onValueChange = { new -> state.edit { replace(0, length, new) } },
                textStyle = androidx.compose.ui.text.TextStyle(
                    color = cs.onSurface,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 380.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(8.dp),
                decorationBox = { inner ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(cs.onSurface.copy(alpha = 0.04f), RoundedCornerShape(10.dp))
                            .padding(8.dp),
                    ) { inner() }
                },
            )
        }
    }
}
