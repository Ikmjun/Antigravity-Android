package com.agyapp.client

/**
 * 多选复制的文本拼接：按原有顺序，每条格式为「角色：文本」，
 * 条与条之间空一行；空白消息直接跳过。
 */
internal fun buildMultiCopyText(items: List<Pair<String, String>>): String =
    items.mapNotNull { (role, text) ->
        val t = text.trim()
        if (t.isEmpty()) null else "$role：$t"
    }.joinToString("\n\n")
