package com.agyapp.client

/**
 * 多选复制的文本拼接：按原有顺序，每条格式为「角色：文本」，
 * 条与条之间空一行；空白消息直接跳过。
 */
internal fun buildMultiCopyText(items: List<Pair<String, String>>): String =
    items.mapNotNull { (role, text) ->
        // #244：只去掉尾部空白，保留正文自身的首行缩进
        val t = text.trimEnd()
        if (t.isBlank()) null else "$role：$t"
    }.joinToString("\n\n")
