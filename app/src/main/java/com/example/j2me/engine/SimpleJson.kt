package com.example.j2me.engine

/**
 * Lightweight pure-Kotlin JSON reader/writer so core engine components
 * (PerGameOverride, CrashReportManager, JarIndexCache) work identically on
 * Android and pure JVM unit tests without android.jar org.json stub failures.
 */
internal object SimpleJson {

    fun parseObject(text: String): Map<String, Any?>? {
        val trimmed = text.trim()
        if (!trimmed.startsWith("{")) return null
        val parser = Parser(trimmed)
        val value = parser.parseValue()
        return value as? Map<String, Any?>
    }

    fun stringify(value: Any?, indent: Int = 0, level: Int = 0): String {
        val sb = StringBuilder()
        writeValue(sb, value, indent, level)
        return sb.toString()
    }

    private fun writeValue(sb: StringBuilder, value: Any?, indent: Int, level: Int) {
        when (value) {
            null -> sb.append("null")
            is Boolean -> sb.append(value)
            is Number -> sb.append(value.toString())
            is String -> writeString(sb, value)
            is Map<*, *> -> {
                if (value.isEmpty()) {
                    sb.append("{}")
                    return
                }
                sb.append("{")
                var first = true
                for ((k, v) in value) {
                    if (!first) sb.append(",")
                    first = false
                    if (indent > 0) {
                        sb.append('\n')
                        repeat((level + 1) * indent) { sb.append(' ') }
                    }
                    writeString(sb, k.toString())
                    sb.append(if (indent > 0) ": " else ":")
                    writeValue(sb, v, indent, level + 1)
                }
                if (indent > 0) {
                    sb.append('\n')
                    repeat(level * indent) { sb.append(' ') }
                }
                sb.append("}")
            }
            is Iterable<*> -> {
                val items = value.toList()
                if (items.isEmpty()) {
                    sb.append("[]")
                    return
                }
                sb.append("[")
                items.forEachIndexed { idx, item ->
                    if (idx > 0) sb.append(",")
                    if (indent > 0) {
                        sb.append('\n')
                        repeat((level + 1) * indent) { sb.append(' ') }
                    }
                    writeValue(sb, item, indent, level + 1)
                }
                if (indent > 0) {
                    sb.append('\n')
                    repeat(level * indent) { sb.append(' ') }
                }
                sb.append("]")
            }
            else -> writeString(sb, value.toString())
        }
    }

    private fun writeString(sb: StringBuilder, s: String) {
        sb.append('"')
        for (ch in s) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
    }

    private class Parser(private val s: String) {
        private var pos = 0

        fun parseValue(): Any? {
            skipWs()
            if (pos >= s.length) error("Unexpected EOF")
            return when (val ch = s[pos]) {
                '{' -> parseObj()
                '[' -> parseArr()
                '"' -> parseStr()
                't' -> expect("true", true)
                'f' -> expect("false", false)
                'n' -> expect("null", null)
                '-', in '0'..'9' -> parseNum()
                else -> error("Unexpected char '$ch' at $pos")
            }
        }

        private fun parseObj(): Map<String, Any?> {
            pos++ // '{'
            skipWs()
            val map = linkedMapOf<String, Any?>()
            if (pos < s.length && s[pos] == '}') {
                pos++
                return map
            }
            while (pos < s.length) {
                skipWs()
                val key = parseStr()
                skipWs()
                if (pos >= s.length || s[pos] != ':') error("Expected ':' at $pos")
                pos++
                val value = parseValue()
                map[key] = value
                skipWs()
                if (pos >= s.length) error("Unterminated object")
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> { pos++; return map }
                    else -> error("Expected ',' or '}' at $pos")
                }
            }
            error("Unterminated object")
        }

        private fun parseArr(): List<Any?> {
            pos++ // '['
            skipWs()
            val list = mutableListOf<Any?>()
            if (pos < s.length && s[pos] == ']') {
                pos++
                return list
            }
            while (pos < s.length) {
                list.add(parseValue())
                skipWs()
                if (pos >= s.length) error("Unterminated array")
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> { pos++; return list }
                    else -> error("Expected ',' or ']' at $pos")
                }
            }
            error("Unterminated array")
        }

        private fun parseStr(): String {
            if (pos >= s.length || s[pos] != '"') error("Expected '\"' at $pos")
            pos++
            val sb = StringBuilder()
            while (pos < s.length) {
                val ch = s[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= s.length) error("Unterminated escape")
                        when (val esc = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                val hex = s.substring(pos, (pos + 4).coerceAtMost(s.length))
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            error("Unterminated string")
        }

        private fun parseNum(): Number {
            val start = pos
            while (pos < s.length && s[pos] in "0123456789+-.eE") {
                pos++
            }
            val raw = s.substring(start, pos)
            return if ('.' in raw || 'e' in raw || 'E' in raw) raw.toDouble() else raw.toLong()
        }

        private fun expect(kw: String, value: Any?): Any? {
            if (!s.startsWith(kw, pos)) error("Expected $kw at $pos")
            pos += kw.length
            return value
        }

        private fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }
    }
}
