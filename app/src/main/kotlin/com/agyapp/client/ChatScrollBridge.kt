package com.agyapp.client

import androidx.compose.runtime.staticCompositionLocalOf

/** 由聊天页提供：把像素增量直接滚到消息列表（LazyListState.dispatchRawDelta）。 */
internal val LocalChatScrollBy = staticCompositionLocalOf<((Float) -> Unit)?> { null }
