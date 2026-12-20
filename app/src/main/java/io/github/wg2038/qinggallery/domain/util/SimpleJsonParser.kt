package io.github.wg2038.qinggallery.domain.util

/**
 * Dependency-free pure-Kotlin recursive descent JSON parser and string escaper,
 * avoiding Android `org.json` stubs so unit tests execute identically on JVM and Android.
 */
object SimpleJsonParser {

    /** Maximum container nesting accepted by [parse]; deeper input is rejected. */
    const val MAX_DEPTH = 64

    fun parse(rawJson: String): Any? = JsonScanner(rawJson, MAX_DEPTH).parseValue()

    @Suppress("UNCHECKED_CAST")
    fun parseObject(rawJson: String): Map<String, Any?> =
        parse(rawJson) as? Map<String, Any?> ?: error("JSON root must be an object")

    @Suppress("UNCHECKED_CAST")
    fun parseArray(rawJson: String): List<Any?> =
        parse(rawJson) as? List<Any?> ?: error("JSON root must be an array")
}

private val JSON_NUMBER_REGEX = Regex("^-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?$")

private class JsonScanner(
    private val input: String,
    private val maxDepth: Int,
) {
    private var pos = 0

    fun parseValue(): Any? {
        val result = parseValue(depth = 0)
        skipWhitespace()
        require(pos == input.length) { "Unexpected trailing content at $pos" }
        return result
    }

    private fun parseValue(depth: Int): Any? {
        skipWhitespace()
        require(pos < input.length) { "Unexpected end of JSON" }
        return when (val ch = input[pos]) {
            '{' -> {
                requireDepth(depth)
                parseObject(depth)
            }
            '[' -> {
                requireDepth(depth)
                parseArray(depth)
            }
            '"' -> parseString()
            't' -> expectLiteral("true", true)
            'f' -> expectLiteral("false", false)
            'n' -> expectLiteral("null", null)
            '-', in '0'..'9' -> parseNumber()
            else -> error("Unexpected JSON char '$ch' at $pos")
        }
    }

    private fun requireDepth(depth: Int) {
        if (depth >= maxDepth) {
            error("JSON nesting exceeds maximum depth of $maxDepth")
        }
    }

    private fun parseObject(depth: Int): Map<String, Any?> {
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
            map[key] = parseValue(depth + 1)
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

    private fun parseArray(depth: Int): List<Any?> {
        pos++
        val list = ArrayList<Any?>()
        skipWhitespace()
        if (peek() == ']') {
            pos++
            return list
        }
        while (true) {
            list.add(parseValue(depth + 1))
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
                            val hex = input.substring(pos, pos + 4)
                            require(hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                                "Invalid unicode escape '\\u$hex'"
                            }
                            sb.append(hex.toInt(16).toChar())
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
        require(JSON_NUMBER_REGEX.matches(token)) { "Invalid JSON number '$token'" }
        if (token.indexOfAny(charArrayOf('.', 'e', 'E')) < 0) {
            token.toLongOrNull()?.let { return it }
        }
        val value = token.toDouble()
        require(value.isFinite()) { "Non-finite JSON number '$token'" }
        return value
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
