package com.agyapp.client

import androidx.compose.runtime.staticCompositionLocalOf

/** 由聊天页提供：把像素增量滚到消息列表，返回实际消费量（LazyListState.dispatchRawDelta）。 */
internal val LocalChatScrollBy = staticCompositionLocalOf<((Float) -> Float)?> { null }

/** 惯性滚动：把 fling 速度（px/s，正=内容向下滚）交给聊天列表。 */
internal val LocalChatFling = staticCompositionLocalOf<((Float) -> Unit)?> { null }

/** 放大查看 WebView 卡片：请求在二级页面全屏打开。 */
internal data class WebViewZoomRequest(val html: String, val title: String)

/** 由聊天页提供：点击 WebView 卡片「放大」时调用，把卡片开成二级页面。 */
internal val LocalWebViewZoom = staticCompositionLocalOf<((WebViewZoomRequest) -> Unit)?> { null }

/** 把一段文本当作用户消息发回当前会话（表单提交等）。 */
internal val LocalChatSend = staticCompositionLocalOf<((String) -> Unit)?> { null }

/** 当前卡片所属会话（收藏时记录来源）。 */
internal data class CardSource(val sessionId: String, val sessionTitle: String)
internal val LocalCardSource = staticCompositionLocalOf<CardSource?> { null }
