package com.agyapp.client

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 后端「登录 / 凭据」弹窗：设置页「AI 后端」和聊天页错误卡「去登录」共用。
 *
 * 两类凭据：
 *  - API Key / 环境变量：按 [Backends.keyFields] 渲染输入框，保存进后端独立 HOME 的 .agyapp-env
 *    （codex 走 `codex login --with-api-key`，claude 写 .agyapp-api-key）；
 *  - 浏览器 OAuth：codex（codex login 本地回调链接）、claude（setup-token 长效 token，粘贴授权码）。
 *    Claude 的 token 由 [Backends.startLogin] 捕获后写入 .agyapp-oauth-token。
 */
@Composable
internal fun BackendLoginDialog(
    s: AgySession,
    spec: BackendSpec,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    val fields = remember(spec.id) { Backends.keyFields(spec).orEmpty() }
    var values by remember(spec.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var loaded by remember(spec.id) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var message by remember(spec.id) { mutableStateOf<String?>(null) }
    var messageIsError by remember(spec.id) { mutableStateOf(false) }

    var oauthLines by remember(spec.id) { mutableStateOf<List<String>>(emptyList()) }
    var oauthUrl by remember(spec.id) { mutableStateOf<String?>(null) }
    var oauthDone by remember(spec.id) { mutableStateOf<String?>(null) }
    var oauthRunning by remember(spec.id) { mutableStateOf(false) }
    var codeInput by remember(spec.id) { mutableStateOf("") }
    var claudeOauthReady by remember(spec.id) { mutableStateOf(false) }

    LaunchedEffect(spec.id) {
        val (old, oauthReady) = withContext(Dispatchers.IO) {
            Backends.loadEnvValues(ctx, spec) to runCatching { Backends.claudeOAuthReady(ctx, spec) }.getOrDefault(false)
        }
        values = fields.associate { it.env to (old[it.env] ?: "") }
        claudeOauthReady = oauthReady
        loaded = true
    }

    fun close() {
        Backends.stopLogin()
        onDismiss()
    }

    fun openUrl(url: String) {
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            Toast.makeText(ctx, "无法打开浏览器，请手动访问 $url", Toast.LENGTH_LONG).show()
        }
    }

    fun startOAuth() {
        oauthLines = emptyList()
        oauthUrl = null
        oauthDone = null
        oauthRunning = true
        val p = Backends.startLogin(
            ctx, spec,
            onLine = { line -> s.main.post { oauthLines = (oauthLines + line).takeLast(30) } },
            onExit = { code ->
                s.main.post {
                    oauthRunning = false
                    if (code == 0) {
                        oauthDone = "登录成功"
                        if (s.backendId == spec.id) s.restartBackendAcp()
                        Toast.makeText(ctx, "${spec.label} 登录成功", Toast.LENGTH_SHORT).show()
                        Thread {
                            val ready = runCatching { Backends.claudeOAuthReady(ctx, spec) }.getOrDefault(false)
                            s.main.post { claudeOauthReady = ready }
                        }.start()
                    } else {
                        oauthDone = "登录未完成（退出码 $code）"
                    }
                }
            },
            onUrl = { url -> s.main.post { oauthUrl = url } },
        )
        if (p == null) {
            oauthRunning = false
            oauthDone = "无法启动登录进程：缺少 Linux 环境或 PTY 组件"
        }
    }

    Dialog(
        onDismissRequest = { if (!saving) close() },
        title = "登录 ${spec.label}",
        dismissAction = CouiDialogAction("关闭", onClick = { if (!saving) close() }),
        confirmAction = CouiDialogAction(
            text = when {
                saving -> "保存中…"
                fields.isEmpty() -> "完成"
                else -> "保存凭据"
            },
            style = CouiButtonStyle.Primary,
            onClick = {
                if (saving) return@CouiDialogAction
                if (fields.isEmpty()) {
                    close()
                    return@CouiDialogAction
                }
                saving = true
                message = null
                val snapshot = values
                Thread {
                    val ok = runCatching { Backends.saveKey(ctx, spec, snapshot) }.getOrDefault(false)
                    s.main.post {
                        saving = false
                        if (ok) {
                            if (s.backendId == spec.id) s.restartBackendAcp()
                            Toast.makeText(ctx, "凭据已保存", Toast.LENGTH_SHORT).show()
                            close()
                        } else {
                            message = "保存失败：必填项为空，或填写内容含换行/空白"
                            messageIsError = true
                        }
                    }
                }.start()
            },
        ),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp)
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = Backends.loginSummary(spec),
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurfaceVariant,
            )

            if (fields.isNotEmpty()) {
                fields.forEach { f ->
                    val v = values[f.env] ?: ""
                    val secret = f.env.contains("KEY") || f.env.contains("TOKEN")
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(text = f.label, kind = CouiTextKind.ItemValue, color = cs.onSurface)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(CouiShape(12.dp, 3f))
                                    .background(cs.onSurface.copy(alpha = 0.05f)),
                            ) {
                                FieldBox(
                                    value = v,
                                    placeholder = f.placeholder.ifEmpty { f.label },
                                    cs = cs,
                                    singleLine = true,
                                    mono = !secret,
                                    secret = secret,
                                ) {
                                    values = values + (f.env to it)
                                    message = null
                                }
                            }
                            if (f.linkUrl.isNotEmpty()) {
                                Button(
                                    text = "获取",
                                    style = CouiButtonStyle.Secondary,
                                    onClick = { openUrl(f.linkUrl) },
                                )
                            }
                        }
                    }
                }
            }

            if (spec.id == "claude" && claudeOauthReady) {
                Text(
                    text = "已通过浏览器登录（长效 OAuth token 已保存，优先于 API Key）",
                    kind = CouiTextKind.ItemSummary,
                    color = cs.accent,
                )
            }

            if (Backends.supportsBrowserLogin(spec)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        text = if (oauthRunning) "重新获取登录链接" else "使用浏览器登录",
                        style = CouiButtonStyle.Secondary,
                        onClick = { startOAuth() },
                    )
                    if (oauthUrl != null) {
                        Button(
                            text = "打开登录页",
                            style = CouiButtonStyle.Primary,
                            onClick = { openUrl(oauthUrl!!) },
                        )
                    }
                }
                if (oauthUrl != null && oauthDone == null) {
                    Text(
                        text = if (spec.id == "claude") "在浏览器打开登录页完成授权后，把页面给出的授权码粘贴到下面提交。"
                        else "在浏览器打开登录页完成授权，完成后回到这里即可。",
                        kind = CouiTextKind.GroupFooter,
                        color = cs.onSurfaceVariant,
                    )
                }
                if (spec.id == "claude" && oauthUrl != null && oauthDone == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(CouiShape(12.dp, 3f))
                                .background(cs.onSurface.copy(alpha = 0.05f)),
                        ) {
                            FieldBox(
                                value = codeInput,
                                placeholder = "粘贴授权码",
                                cs = cs,
                                singleLine = true,
                                mono = true,
                            ) { codeInput = it }
                        }
                        Button(
                            text = "提交授权码",
                            style = CouiButtonStyle.Secondary,
                            enabled = codeInput.isNotBlank(),
                            onClick = {
                                val ok = Backends.submitLoginCode(codeInput)
                                if (ok) {
                                    codeInput = ""
                                    oauthDone = null
                                    message = "已提交授权码，等待返回长效 token…"
                                    messageIsError = false
                                } else {
                                    message = "提交失败：登录进程已结束，请重新点「使用浏览器登录」"
                                    messageIsError = true
                                }
                            },
                        )
                    }
                }
                oauthDone?.let {
                    Text(
                        text = it,
                        kind = CouiTextKind.ItemSummary,
                        color = if (it == "登录成功") cs.accent else cs.onSurfaceVariant,
                    )
                }
                if (oauthLines.isNotEmpty() && oauthDone == null) {
                    Text(
                        text = oauthLines.joinToString("\n"),
                        kind = CouiTextKind.GroupFooter,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 120.dp).verticalScroll(rememberScrollState()),
                    )
                }
            }

            message?.let {
                Text(
                    text = it,
                    kind = CouiTextKind.ItemSummary,
                    color = if (messageIsError) CouiDestructive else cs.onSurfaceVariant,
                )
            }
            if (!loaded) {
                Text(text = "正在读取当前凭据…", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun FieldBox(
    value: String,
    placeholder: String,
    cs: com.itos.coui.theme.CouiColorScheme,
    singleLine: Boolean = true,
    mono: Boolean = false,
    secret: Boolean = false,
    onValueChange: (String) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        if (value.isEmpty()) {
            Text(text = placeholder, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = if (secret) KeyboardOptions(keyboardType = KeyboardType.Password) else KeyboardOptions.Default,
            textStyle = TextStyle(
                color = cs.onSurface,
                fontSize = if (mono) 14.sp else 15.sp,
                fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            ),
            cursorBrush = SolidColor(cs.accent),
            modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp),
        )
    }
}
