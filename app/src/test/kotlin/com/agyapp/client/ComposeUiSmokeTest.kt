package com.agyapp.client

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.theme.CouiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Robolectric 驱动的 Compose UI 冒烟测试：
 * 只做语义/文本断言，不做像素截图比对。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
// 本机是 linux-aarch64：Robolectric NATIVE 图形模式不支持 linux-aarch64，用默认 LEGACY 图形模式；
// conscrypt 同样没有 aarch64-linux 的 native 库，关掉以免 UnsatisfiedLinkError
@ConscryptMode(ConscryptMode.Mode.OFF)
class ComposeUiSmokeTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun trace_collapsesAndKeepsOriginalIndices() {
        val calls = androidx.compose.runtime.mutableStateOf(listOf(
            ToolCall("update_plan", "", planItems = listOf(TaskItem("甲", "pending"))),
            ToolCall("demo", "alpha", running = false, failed = true),
        ))
        var index = -1
        rule.setContent {
            CouiTheme(darkTheme = false) {
                ExecutionTrace(calls.value, {}, {}) { index = it }
            }
        }
        rule.onNodeWithText("1 项失败").assertIsDisplayed()
        rule.onNodeWithText("alpha", substring = true).assertDoesNotExist()
        rule.onNodeWithText("执行轨迹 · 1 步").performClick()
        rule.runOnIdle { calls.value = calls.value + ToolCall("other", "beta") }
        rule.onNodeWithText("beta", substring = true).performClick()
        rule.runOnIdle { assertEquals(2, index) }
        rule.onNodeWithText("执行轨迹 · 2 步").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("beta", substring = true).assertDoesNotExist()
    }

    @Test
    fun plan_updatesWhileCollapsed() {
        fun snapshot(status: String) = acpPlanItems(org.json.JSONObject(
            """{"sessionUpdate":"plan_update","plan":{"type":"items","entries":[{"content":"验收","status":"$status"}]}}"""
        ))
        val call = androidx.compose.runtime.mutableStateOf(
            ToolCall("update_plan", "", expanded = true, planItems = snapshot("in_progress"))
        )
        rule.setContent {
            CouiTheme(darkTheme = false) {
                ToolsGroupCard {
                    ToolCard(call.value, {}, {}) {
                        call.value = call.value.copy(expanded = !call.value.expanded)
                    }
                }
            }
        }
        rule.onNodeWithContentDescription("进行中").assertIsDisplayed()
        rule.onNodeWithText("任务清单 · 0/1").performClick()
        rule.runOnIdle { call.value = call.value.copy(planItems = snapshot("completed")) }
        rule.waitForIdle()
        rule.onNodeWithText("验收").assertDoesNotExist()
        rule.onNodeWithText("任务清单 · 1/1").performClick()
        rule.onNodeWithContentDescription("已完成").assertIsDisplayed()
        rule.onNodeWithText("验收").assertIsDisplayed()
    }

    @Test
    fun inlineCard_headerAndText_isDisplayed() {
        rule.setContent {
            CouiTheme(darkTheme = false) {
                InlineCard {
                    InlineCardHeader(title = "卡片标题")
                    CouiText(
                        text = "卡片正文内容",
                        kind = CouiTextKind.ItemSummary,
                        color = CouiTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        rule.onNodeWithText("卡片标题").assertIsDisplayed()
        rule.onNodeWithText("卡片正文内容").assertIsDisplayed()
    }

    @Test
    fun inlineCardButton_click_invokesCallback() {
        var clicked = 0
        rule.setContent {
            CouiTheme(darkTheme = false) {
                InlineCardButton(text = "点我", onClick = { clicked++ })
            }
        }
        rule.onNodeWithText("点我").assertIsDisplayed()
        rule.onNodeWithText("点我").performClick()
        rule.waitForIdle()
        assertEquals(1, clicked)
    }

    @Test
    fun aiCardItem_statistic_rendersTitleAndMetric() {
        val raw = """{"type":"statistic","title":"性能指标","data":{"items":[{"label":"CPU","value":"42","unit":"%"}]}}"""
        val parsed = parseAiCards(raw)
        assertTrue(parsed is AiCardParseResult.Ok)
        val card = (parsed as AiCardParseResult.Ok).cards[0]
        var copied = ""
        rule.setContent {
            CouiTheme(darkTheme = false) {
                CompositionLocalProvider(
                    LocalChatSend provides { msg -> copied = msg },
                    LocalCardSource provides null,
                ) {
                    AiCardItem(card = card, onCopy = { copied = it })
                }
            }
        }
        rule.onNodeWithText("性能指标").assertIsDisplayed()
        rule.onNodeWithText("CPU").assertIsDisplayed()
        rule.onNodeWithText("42").assertIsDisplayed()
        assertEquals("", copied)
    }

    @Test
    fun aiCardItem_warning_rendersDescription() {
        val raw = """{"type":"warning","title":"风险提示","description":"磁盘空间不足 5%","data":{"level":"high","reasons":["缓存过大"]}}"""
        val parsed = parseAiCards(raw) as AiCardParseResult.Ok
        val card = parsed.cards[0]
        rule.setContent {
            CouiTheme(darkTheme = false) {
                CompositionLocalProvider(LocalCardSource provides null) {
                    AiCardItem(card = card, onCopy = {})
                }
            }
        }
        rule.onNodeWithText("风险提示").assertIsDisplayed()
        rule.onNodeWithText("磁盘空间不足 5%").assertIsDisplayed()
        rule.onNodeWithText("高风险").assertIsDisplayed()
    }

    @Test
    fun markdownBody_headingTableAndRule_rendersWithoutCrash() {
        val md = """
            # 测试标题

            | 名称 | 数量 |
            | --- | --- |
            | 苹果 | 12 |

            ---

            正文段落
        """.trimIndent()
        rule.setContent {
            CouiTheme(darkTheme = false) {
                CompositionLocalProvider(
                    LocalChatSend provides {},
                    LocalCardSource provides null,
                    LocalWebViewZoom provides {},
                ) {
                    MarkdownBody(
                        text = md,
                        color = Color(0xFF111111),
                        muted = Color(0xFF888888),
                        accent = Color(0xFF0080FF),
                        webviewEnabled = false,
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("测试标题").assertIsDisplayed()
        rule.onNodeWithText("苹果").assertIsDisplayed()
        rule.onNodeWithText("12").assertIsDisplayed()
        rule.onNodeWithText("正文段落").assertIsDisplayed()
    }
}
