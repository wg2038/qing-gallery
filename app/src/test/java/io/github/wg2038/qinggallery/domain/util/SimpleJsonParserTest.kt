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
}
