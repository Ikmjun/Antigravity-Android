package com.agyapp.client

/** 代码 token 分类，渲染层按分类取主题色。 */
internal enum class CodeTokenKind { Plain, Keyword, String, Comment, Number, Function }

internal data class CodeToken(val text: String, val kind: CodeTokenKind)

private fun normalizeLang(lang: String): String =
    lang.trim().lowercase().substringBefore(' ').substringBefore('{').substringBefore(',')

private fun familyOf(lang: String): String = when (lang) {
    "kotlin", "kt", "kts", "java" -> "jvm"
    "python", "py", "python3" -> "python"
    "javascript", "js", "jsx", "typescript", "ts", "tsx", "mjs", "cjs" -> "js"
    "json", "json5" -> "json"
    "bash", "sh", "shell", "zsh", "console", "shellscript" -> "shell"
    "xml", "html", "htm", "svg", "xhtml" -> "markup"
    "c", "h", "cpp", "c++", "cc", "hpp", "cxx" -> "c"
    "rust", "rs" -> "rust"
    "go", "golang" -> "go"
    "sql", "mysql", "postgresql", "sqlite" -> "sql"
    else -> "plain"
}

private val CommonKeywords = setOf(
    "true", "false", "null", "nil", "none", "None", "True", "False", "undefined",
)

private val JvmKeywords = CommonKeywords + setOf(
    "fun", "val", "var", "class", "object", "interface", "enum", "data", "sealed",
    "override", "private", "public", "protected", "internal", "companion", "suspend",
    "abstract", "open", "final", "lateinit", "inline", "infix", "operator", "tailrec",
    "if", "else", "when", "switch", "case", "default", "for", "while", "do",
    "break", "continue", "return", "import", "package", "as", "in", "is",
    "try", "catch", "finally", "throw", "new", "this", "super", "static", "void",
    "int", "long", "short", "byte", "char", "float", "double", "boolean", "string",
    "extends", "implements", "instanceof", "synchronized", "volatile", "transient",
    "const", "let", "function", "async", "await", "export", "typeof", "yield",
)

private val PythonKeywords = CommonKeywords + setOf(
    "def", "class", "lambda", "pass", "with", "yield", "from", "import", "as",
    "if", "elif", "else", "for", "while", "break", "continue", "return", "try",
    "except", "finally", "raise", "assert", "global", "nonlocal", "del", "in",
    "is", "not", "and", "or", "async", "await", "match", "case",
)

private val JsKeywords = CommonKeywords + setOf(
    "const", "let", "var", "function", "class", "extends", "super", "this", "new",
    "if", "else", "switch", "case", "default", "for", "while", "do", "break",
    "continue", "return", "try", "catch", "finally", "throw", "import", "export",
    "from", "as", "async", "await", "yield", "typeof", "instanceof", "delete",
    "void", "in", "of", "static", "get", "set", "interface", "type", "enum",
    "implements", "public", "private", "protected", "readonly", "declare", "namespace",
)

private val ShellKeywords = setOf(
    "if", "then", "else", "elif", "fi", "for", "while", "do", "done", "case",
    "esac", "in", "function", "return", "export", "local", "readonly", "set",
    "unset", "source", "echo", "exit", "true", "false",
)

private val CKeywords = CommonKeywords + setOf(
    "if", "else", "switch", "case", "default", "for", "while", "do", "break",
    "continue", "return", "goto", "sizeof", "typedef", "struct", "union", "enum",
    "static", "extern", "const", "volatile", "register", "inline", "void", "int",
    "long", "short", "char", "float", "double", "signed", "unsigned", "class",
    "public", "private", "protected", "template", "typename", "namespace", "using",
    "new", "delete", "this", "operator", "virtual", "override", "try", "catch",
    "throw", "auto", "nullptr", "bool",
)

private val RustKeywords = CommonKeywords + setOf(
    "fn", "let", "mut", "pub", "use", "mod", "struct", "enum", "impl", "trait",
    "for", "in", "while", "loop", "if", "else", "match", "return", "break",
    "continue", "const", "static", "type", "where", "as", "crate", "self", "Self",
    "super", "async", "await", "move", "ref", "unsafe", "extern", "dyn",
)

private val GoKeywords = CommonKeywords + setOf(
    "func", "package", "import", "var", "const", "type", "struct", "interface",
    "go", "defer", "chan", "select", "case", "default", "if", "else", "for",
    "range", "switch", "break", "continue", "return", "map", "make", "new",
    "len", "cap", "append", "copy", "delete", "nil", "true", "false",
)

private val SqlKeywords = setOf(
    "select", "from", "where", "insert", "into", "values", "update", "set",
    "delete", "create", "table", "drop", "alter", "index", "view", "join",
    "inner", "left", "right", "outer", "on", "group", "by", "order", "having",
    "limit", "offset", "union", "all", "distinct", "as", "and", "or", "not",
    "null", "is", "in", "like", "between", "exists", "case", "when", "then",
    "else", "end", "primary", "key", "foreign", "references", "default", "count",
    "sum", "avg", "min", "max", "true", "false",
)

private fun keywordsFor(family: String): Set<String> = when (family) {
    "jvm" -> JvmKeywords
    "python" -> PythonKeywords
    "js" -> JsKeywords
    "shell" -> ShellKeywords
    "c" -> CKeywords
    "rust" -> RustKeywords
    "go" -> GoKeywords
    "sql" -> SqlKeywords
    "json" -> setOf("true", "false", "null")
    else -> emptySet()
}

private fun supportsSlashComment(family: String): Boolean =
    family == "jvm" || family == "js" || family == "c" || family == "rust" || family == "go" || family == "sql"

private fun supportsHashComment(family: String): Boolean =
    family == "python" || family == "shell"

private fun supportsBlockComment(family: String): Boolean =
    family == "jvm" || family == "js" || family == "c" || family == "rust" || family == "go" || family == "sql"

private fun supportsBacktick(family: String): Boolean =
    family == "js" || family == "shell"

private fun isSqlCaseInsensitive(family: String): Boolean = family == "sql"

/**
 * 纯文本单遍扫描，把代码切成「每行一组 token」。
 * 未知语言 / 空 lang 一律返回按行的 Plain token；不抛异常。
 */
internal fun highlightCode(code: String, lang: String): List<List<CodeToken>> {
    // #258：超长代码直接按行 Plain，避免一次完整扫描把主线程拖住
    if (code.length > 60_000) {
        return code.split('\n').map { line ->
            if (line.isEmpty()) emptyList() else listOf(CodeToken(line, CodeTokenKind.Plain))
        }
    }
    val family = familyOf(normalizeLang(lang))
    if (family == "plain") {
        return code.split('\n').map { line ->
            if (line.isEmpty()) emptyList() else listOf(CodeToken(line, CodeTokenKind.Plain))
        }
    }
    val keywords = if (isSqlCaseInsensitive(family)) {
        keywordsFor(family).map { it.lowercase() }.toSet()
    } else {
        keywordsFor(family)
    }
    val lines = ArrayList<MutableList<CodeToken>>()
    lines.add(ArrayList())
    val pending = StringBuilder()

    fun flushPlain() {
        if (pending.isNotEmpty()) {
            appendToLines(lines, pending.toString(), CodeTokenKind.Plain)
            pending.setLength(0)
        }
    }
    fun emit(kind: CodeTokenKind, text: String) {
        flushPlain()
        appendToLines(lines, text, kind)
    }

    val n = code.length
    var i = 0
    while (i < n) {
        val c = code[i]
        when {
            // 行注释 // 或 --
            supportsSlashComment(family) && c == '/' && i + 1 < n && code[i + 1] == '/' -> {
                val end = code.indexOf('\n', i).let { if (it < 0) n else it }
                emit(CodeTokenKind.Comment, code.substring(i, end))
                i = end
            }
            family == "sql" && c == '-' && i + 1 < n && code[i + 1] == '-' -> {
                val end = code.indexOf('\n', i).let { if (it < 0) n else it }
                emit(CodeTokenKind.Comment, code.substring(i, end))
                i = end
            }
            // 块注释 /* ... */
            supportsBlockComment(family) && c == '/' && i + 1 < n && code[i + 1] == '*' -> {
                val close = code.indexOf("*/", i + 2)
                val end = if (close < 0) n else close + 2
                emit(CodeTokenKind.Comment, code.substring(i, end))
                i = end
            }
            // 行注释 #
            supportsHashComment(family) && c == '#' -> {
                val end = code.indexOf('\n', i).let { if (it < 0) n else it }
                emit(CodeTokenKind.Comment, code.substring(i, end))
                i = end
            }
            // 标记语言注释 <!-- ... -->
            family == "markup" && code.startsWith("<!--", i) -> {
                val close = code.indexOf("-->", i + 4)
                val end = if (close < 0) n else close + 3
                emit(CodeTokenKind.Comment, code.substring(i, end))
                i = end
            }
            // #257：字符串字面量 —— markup 家族不走引号状态机；未闭合字符串在行尾终止（行尾反斜杠续行除外）
            family != "markup" && (c == '"' || c == '\'' || (c == '`' && supportsBacktick(family))) -> {
                val quote = c
                var j = i + 1
                while (j < n) {
                    val ch = code[j]
                    if (ch == '\\' && j + 1 < n) {
                        j += 2
                        continue
                    }
                    if (ch == quote) {
                        j++
                        break
                    }
                    if (ch == '\n') break
                    j++
                }
                emit(CodeTokenKind.String, code.substring(i, j))
                i = j
            }
            // 数字字面量
            c.isDigit() && (i == 0 || (!code[i - 1].isLetterOrDigit() && code[i - 1] != '_' && code[i - 1] != '.')) -> {
                var j = i + 1
                while (j < n && (code[j].isLetterOrDigit() || code[j] == '.' || code[j] == '_')) j++
                emit(CodeTokenKind.Number, code.substring(i, j))
                i = j
            }
            // 标识符 / 关键字 / 函数名
            c.isLetter() || c == '_' -> {
                var j = i + 1
                while (j < n && (code[j].isLetterOrDigit() || code[j] == '_')) j++
                val word = code.substring(i, j)
                val lookup = if (isSqlCaseInsensitive(family)) word.lowercase() else word
                when {
                    lookup in keywords -> emit(CodeTokenKind.Keyword, word)
                    j < n && code[j] == '(' -> emit(CodeTokenKind.Function, word)
                    else -> pending.append(word)
                }
                i = j
            }
            else -> {
                pending.append(c)
                i++
            }
        }
    }
    flushPlain()
    return lines
}

private fun appendToLines(
    lines: MutableList<MutableList<CodeToken>>,
    text: String,
    kind: CodeTokenKind,
) {
    if (text.isEmpty()) return
    var start = 0
    while (true) {
        val nl = text.indexOf('\n', start)
        if (nl < 0) {
            if (start < text.length) lines.last().add(CodeToken(text.substring(start), kind))
            return
        }
        if (nl > start) lines.last().add(CodeToken(text.substring(start, nl), kind))
        lines.add(ArrayList())
        start = nl + 1
    }
}
