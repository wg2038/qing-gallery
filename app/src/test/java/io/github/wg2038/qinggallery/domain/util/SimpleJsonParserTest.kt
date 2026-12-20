package io.github.wg2038.qinggallery.domain.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SimpleJsonParserTest {

    @Test
    fun `parses ordinary nested structures`() {
        val parsed = SimpleJsonParser.parseObject(
            """{"name":"qing","tags":[1,2,{"deep":true}],"none":null}""",
        )
        assertEquals("qing", parsed["name"])
        val tags = parsed["tags"] as List<*>
        assertEquals(3, tags.size)
        assertEquals(true, (tags[2] as Map<*, *>)["deep"])
    }

    @Test
    fun `nesting at the maximum depth still parses`() {
        val json = "[".repeat(SimpleJsonParser.MAX_DEPTH) + "1" +
            "]".repeat(SimpleJsonParser.MAX_DEPTH)
        var current: Any? = SimpleJsonParser.parse(json)
        repeat(SimpleJsonParser.MAX_DEPTH) {
            current = (current as List<*>).single()
        }
        assertEquals(1L, current)
    }

    @Test
    fun `nesting beyond the maximum depth fails with a controlled exception`() {
        val depth = SimpleJsonParser.MAX_DEPTH + 40
        val json = "[".repeat(depth) + "1" + "]".repeat(depth)
        val error = assertThrows(IllegalStateException::class.java) {
            SimpleJsonParser.parse(json)
        }
        assertTrue(error.message!!.contains("depth"))
    }

    @Test
    fun `deeply nested objects are rejected too`() {
        val depth = SimpleJsonParser.MAX_DEPTH + 10
        val json = buildString {
            repeat(depth) { append("{\"a\":") }
            append("1")
            repeat(depth) { append("}") }
        }
        assertThrows(IllegalStateException::class.java) {
            SimpleJsonParser.parse(json)
        }
    }

    @Test
    fun `rejects trailing content, invalid unicode escapes, and malformed numbers`() {
        for (invalid in listOf(
            """{}garbage""",
            """[] 1""",
            """"\u+041"""",
            """"\u-001"""",
            """"\u00GG"""",
            "01",
            "-01",
            "1e+",
            "--1",
            "1.",
            "1e9999",
        )) {
            assertThrows("Expected rejection for: $invalid", IllegalArgumentException::class.java) {
                SimpleJsonParser.parse(invalid)
            }
        }
        assertThrows(IllegalStateException::class.java) {
            SimpleJsonParser.parse(".5")
        }

        assertEquals(0L, SimpleJsonParser.parse("0"))
        assertEquals(0L, SimpleJsonParser.parse("-0"))
        assertEquals(123L, SimpleJsonParser.parse("123"))
        assertEquals(1.5, SimpleJsonParser.parse("1.5"))
        assertEquals(100.0, SimpleJsonParser.parse("1e+2"))
        assertEquals(0.25, SimpleJsonParser.parse("2.5E-1"))
        assertEquals("A", SimpleJsonParser.parse(""""\u0041""""))
    }
}
