package io.github.wumisc.midevice.transport.miio

class MiniJsonException(message: String) : Exception(message)

/**
 * 极简 JSON 解析/序列化：不依赖 org.json，使 miio 协议层能在纯 JVM 单测里运行。
 * 仅覆盖 miio 报文需要的 JSON 子集，带深度限制，面对恶意/损坏报文不会栈溢出。
 */
object MiniJson {
    private const val MAX_DEPTH = 48

    fun parse(text: String): Any? {
        val parser = Parser(text)
        val value = parser.readValue(0)
        parser.skipWhitespace()
        if (!parser.eof()) throw MiniJsonException("trailing content at ${parser.pos}")
        return value
    }

    fun stringify(value: Any?): String = buildString { writeValue(this, value) }

    private fun writeValue(sb: StringBuilder, value: Any?) {
        when (value) {
            null -> sb.append("null")
            is String -> writeString(sb, value)
            is Boolean -> sb.append(if (value) "true" else "false")
            is Int, is Long, is Short, is Byte -> sb.append(value.toString())
            is Float -> {
                if (value.isNaN() || value.isInfinite()) throw MiniJsonException("non-finite number")
                sb.append(value.toString())
            }
            is Double -> {
                if (value.isNaN() || value.isInfinite()) throw MiniJsonException("non-finite number")
                sb.append(value.toString())
            }
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((k, v) in value) {
                    if (k !is String) throw MiniJsonException("object key must be string")
                    if (!first) sb.append(',')
                    first = false
                    writeString(sb, k)
                    sb.append(':')
                    writeValue(sb, v)
                }
                sb.append('}')
            }
            is Iterable<*> -> {
                sb.append('[')
                var first = true
                for (v in value) {
                    if (!first) sb.append(',')
                    first = false
                    writeValue(sb, v)
                }
                sb.append(']')
            }
            is Array<*> -> writeValue(sb, value.asList())
            else -> throw MiniJsonException("unsupported value type: ${value::class.java.name}")
        }
    }

    private fun writeString(sb: StringBuilder, value: String) {
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (ch < ' ') {
                    sb.append("\\u")
                    sb.append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
    }

    private class Parser(private val text: String) {
        var pos = 0

        fun eof(): Boolean = pos >= text.length

        fun skipWhitespace() {
            while (pos < text.length && text[pos].let { it == ' ' || it == '\t' || it == '\n' || it == '\r' }) pos++
        }

        fun readValue(depth: Int): Any? {
            if (depth > MAX_DEPTH) throw MiniJsonException("nesting too deep")
            skipWhitespace()
            if (eof()) throw MiniJsonException("unexpected end")
            return when (val ch = text[pos]) {
                '{' -> readObject(depth + 1)
                '[' -> readArray(depth + 1)
                '"' -> readString()
                't' -> readLiteral("true", true)
                'f' -> readLiteral("false", false)
                'n' -> readLiteral("null", null)
                else -> if (ch == '-' || ch in '0'..'9') readNumber() else throw MiniJsonException("unexpected '$ch' at $pos")
            }
        }

        private fun readLiteral(literal: String, value: Any?): Any? {
            if (!text.startsWith(literal, pos)) throw MiniJsonException("invalid literal at $pos")
            pos += literal.length
            return value
        }

        private fun readObject(depth: Int): Map<String, Any?> {
            pos++ // {
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (pos < text.length && text[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                if (pos >= text.length || text[pos] != '"') throw MiniJsonException("expected string key at $pos")
                val key = readString()
                skipWhitespace()
                if (pos >= text.length || text[pos] != ':') throw MiniJsonException("expected ':' at $pos")
                pos++
                map[key] = readValue(depth)
                skipWhitespace()
                if (pos >= text.length) throw MiniJsonException("unterminated object")
                when (text[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw MiniJsonException("expected ',' or '}' at $pos")
                }
            }
        }

        private fun readArray(depth: Int): List<Any?> {
            pos++ // [
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (pos < text.length && text[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(readValue(depth))
                skipWhitespace()
                if (pos >= text.length) throw MiniJsonException("unterminated array")
                when (text[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw MiniJsonException("expected ',' or ']' at $pos")
                }
            }
        }

        private fun readString(): String {
            pos++ // opening quote
            val sb = StringBuilder()
            while (true) {
                if (pos >= text.length) throw MiniJsonException("unterminated string")
                val ch = text[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= text.length) throw MiniJsonException("unterminated escape")
                        when (val esc = text[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > text.length) throw MiniJsonException("bad unicode escape")
                                val hex = text.substring(pos, pos + 4)
                                val code = hex.toIntOrNull(16) ?: throw MiniJsonException("bad unicode escape")
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> throw MiniJsonException("invalid escape '\\$esc'")
                        }
                    }
                    else -> {
                        if (ch < ' ') throw MiniJsonException("control char in string at ${pos - 1}")
                        sb.append(ch)
                    }
                }
            }
        }

        private fun readNumber(): Any {
            val start = pos
            if (pos < text.length && text[pos] == '-') pos++
            if (pos >= text.length) throw MiniJsonException("bad number at $start")
            if (text[pos] == '0') {
                pos++
            } else if (text[pos] in '1'..'9') {
                while (pos < text.length && text[pos] in '0'..'9') pos++
            } else {
                throw MiniJsonException("bad number at $start")
            }
            var isFloat = false
            if (pos < text.length && text[pos] == '.') {
                isFloat = true
                pos++
                if (pos >= text.length || text[pos] !in '0'..'9') throw MiniJsonException("bad fraction at $start")
                while (pos < text.length && text[pos] in '0'..'9') pos++
            }
            if (pos < text.length && (text[pos] == 'e' || text[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
                if (pos >= text.length || text[pos] !in '0'..'9') throw MiniJsonException("bad exponent at $start")
                while (pos < text.length && text[pos] in '0'..'9') pos++
            }
            val token = text.substring(start, pos)
            return if (isFloat) token.toDoubleOrNull() ?: throw MiniJsonException("bad number '$token'")
            else token.toLongOrNull() ?: throw MiniJsonException("bad number '$token'")
        }
    }
}