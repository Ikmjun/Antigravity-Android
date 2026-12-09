package com.agyapp.client

/**
 * 流式文本的长度上限，防止超长 thought / 正文同时撑爆 Compose State 和 sessions.json。
 *
 * 规则：超过 [MAX_STREAM_CHARS] 时保留头部 190_000 + 末尾 10_000，
 * 中间插入一行 `…（内容过长，中间省略 N 字符）…`。
 */

/** 单轮 thoughtText / text 的最大字符数。 */
const val MAX_STREAM_CHARS = 200_000

/** 截断后保留的头部字符数。 */
const val STREAM_HEAD_CHARS = 190_000

/** 截断后保留的末尾字符数（末尾通常是最新的流式进展，优先保住）。 */
const val STREAM_TAIL_CHARS = 10_000

private const val OMIT_TAG = "（内容过长，中间省略"

/** 已截断文本最多比上限多一个省略标记的长度，用于识别"已经截断过"避免重复插入标记。 */
private const val CLAMPED_SLACK = 64

/**
 * 纯函数：把流式文本裁剪到 [MAX_STREAM_CHARS] 以内。
 * 未超长时原样返回（同一引用，零拷贝）；已截断过的文本也原样返回，保证幂等。
 */
fun clampStreamText(s: String): String {
    if (s.length <= MAX_STREAM_CHARS) return s
    // 已经被本函数截断过：结果长度 = 上限 + 标记长度，直接放行，避免二次截断反复插入标记
    if (s.length <= MAX_STREAM_CHARS + CLAMPED_SLACK && s.contains(OMIT_TAG)) return s

    val omitted = s.length - STREAM_HEAD_CHARS - STREAM_TAIL_CHARS
    val head = s.substring(0, STREAM_HEAD_CHARS)
    val tail = s.substring(s.length - STREAM_TAIL_CHARS)
    return buildString(STREAM_HEAD_CHARS + STREAM_TAIL_CHARS + 64) {
        append(head)
        append('\n')
        append('…')
        append(OMIT_TAG)
        append(' ')
        append(omitted)
        append(" 字符）…")
        append('\n')
        append(tail)
    }
}
