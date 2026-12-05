package io.github.wg2038.qinggallery.domain.util

/**
 * Dependency-free pure-Kotlin recursive descent JSON parser and string escaper,
 * avoiding Android `org.json` stubs so unit tests execute identically on JVM and Android.
 */
object SimpleJsonParser {

    fun parse(rawJson: String): Any? = JsonScanner(rawJson).parseValue()

    @Suppress("UNCHECKED_CAST")
    fun parseObject(rawJson: String): Map<String, Any?> =
        parse(rawJson) as? Map<String, Any?> ?: error("JSON root must be an object")

    @Suppress("UNCHECKED_CAST")
    fun parseArray(rawJson: String): List<Any?> =
        parse(rawJson) as? List<Any?> ?: error("JSON root must be an array")

    fun quoteJson(value: String): String = buildString(value.length + 2) {
        append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) {
                    append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    append(ch)
                }
            }
        }
        append('"')
    }
}

private class JsonScanner(private val input: String) {
    private var pos = 0

    fun parseValue(): Any? {
        skipWhitespace()
        require(pos < input.length) { "Unexpected end of JSON" }
        return when (val ch = input[pos]) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't' -> expectLiteral("true", true)
            'f' -> expectLiteral("false", false)
            'n' -> expectLiteral("null", null)
            '-', in '0'..'9' -> parseNumber()
            else -> error("Unexpected JSON char '$ch' at $pos")
        }
    }

    private fun parseObject(): Map<String, Any?> {
        pos++
        val map = LinkedHashMap<String, Any?>()
        skipWhitespace()
        if (peek() == '}') {
            pos++
            return map
        }
        while (true) {
            skipWhitespace()
            require(peek() == '"') { "Expected JSON key at $pos" }
            val key = parseString()
            skipWhitespace()
            require(peek() == ':') { "Expected ':' at $pos" }
            pos++
            map[key] = parseValue()
            skipWhitespace()
            when (peek()) {
                ',' -> pos++
                '}' -> {
                    pos++
                    return map
                }
                else -> error("Expected ',' or '}' at $pos")
            }
        }
    }

    private fun parseArray(): List<Any?> {
        pos++
        val list = ArrayList<Any?>()
        skipWhitespace()
        if (peek() == ']') {
            pos++
            return list
        }
        while (true) {
            list.add(parseValue())
            skipWhitespace()
            when (peek()) {
                ',' -> pos++
                ']' -> {
                    pos++
                    return list
                }
                else -> error("Expected ',' or ']' at $pos")
            }
        }
    }

    private fun parseString(): String {
        pos++
        val sb = StringBuilder()
        while (pos < input.length) {
            val ch = input[pos++]
            when (ch) {
                '"' -> return sb.toString()
                '\\' -> {
                    require(pos < input.length) { "Unterminated escape" }
                    when (val esc = input[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            require(pos + 4 <= input.length) { "Invalid unicode escape" }
                            val code = input.substring(pos, pos + 4).toInt(16)
                            sb.append(code.toChar())
                            pos += 4
                        }
                        else -> error("Invalid escape '\\$esc'")
                    }
                }
                else -> sb.append(ch)
            }
        }
        error("Unterminated JSON string")
    }

    private fun parseNumber(): Number {
        val start = pos
        while (pos < input.length && input[pos] in "-+0123456789.eE") {
            pos++
        }
        val token = input.substring(start, pos)
        return token.toLongOrNull() ?: token.toDouble()
    }

    private fun <T> expectLiteral(lit: String, value: T): T {
        require(input.startsWith(lit, startIndex = pos)) { "Expected $lit at $pos" }
        pos += lit.length
        return value
    }

    private fun peek(): Char {
        require(pos < input.length) { "Unexpected EOF" }
        return input[pos]
    }

    private fun skipWhitespace() {
        while (pos < input.length && input[pos].isWhitespace()) pos++
    }
}
