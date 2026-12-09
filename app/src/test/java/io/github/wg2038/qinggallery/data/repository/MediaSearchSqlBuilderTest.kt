package io.github.wg2038.qinggallery.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaSearchSqlBuilderTest {

    @Test
    fun `non-fts fallback omits media_fts virtual table and binds like patterns`() {
        val spec = MediaRepositoryImpl.buildSearchSqlSpec(
            rawQuery = "hangzhou sunset",
            ftsReady = false,
        )

        assertFalse(spec.sql.contains("media_fts"))
        assertTrue(spec.sql.contains("displayName LIKE ?"))
        assertEquals(
            listOf(
                "%hangzhou sunset%",
                "%hangzhou sunset%",
                "%hangzhou sunset%",
                "%hangzhou sunset%",
                "%hangzhou sunset%",
            ),
            spec.bindArgs,
        )
    }

    @Test
    fun `fts enabled mode sanitizes tokens and skips the like fallback for ascii words`() {
        val spec = MediaRepositoryImpl.buildSearchSqlSpec(
            rawQuery = "trip* (2025)",
            ftsReady = true,
        )

        assertTrue(spec.sql.contains("media_fts MATCH ?"))
        assertFalse(spec.sql.contains("LIKE ?"))
        assertEquals(listOf("trip* AND 2025*"), spec.bindArgs)
    }

    @Test
    fun `cjk substring searches use the like path because unicode61 cannot segment them`() {
        val spec = MediaRepositoryImpl.buildSearchSqlSpec(
            rawQuery = "杭州",
            ftsReady = true,
        )

        assertFalse(spec.sql.contains("media_fts"))
        assertEquals(5, spec.bindArgs.size)
        assertEquals("%杭州%", spec.bindArgs.first())
        assertTrue(MediaRepositoryImpl.containsCjkText("2025年杭州"))
        assertFalse(MediaRepositoryImpl.containsCjkText("hangzhou 2025"))
    }

    @Test
    fun `punctuation and underscore queries keep the literal like path`() {
        val spec = MediaRepositoryImpl.buildSearchSqlSpec(
            rawQuery = "IMG_2024.jpg",
            ftsReady = true,
        )

        assertFalse(spec.sql.contains("media_fts"))
        assertEquals("%IMG\\_2024.jpg%", spec.bindArgs.first())
        assertFalse(MediaRepositoryImpl.isFtsIndexFriendlyQuery(listOf("IMG_2024.jpg")))
        assertTrue(MediaRepositoryImpl.isFtsIndexFriendlyQuery(listOf("IMG", "2024")))
    }

    @Test
    fun `like fallback escapes wildcard metacharacters instead of matching everything`() {
        val spec = MediaRepositoryImpl.buildSearchSqlSpec(
            rawQuery = "100%_\\",
            ftsReady = false,
        )

        assertTrue(spec.sql.contains("LIKE ? ESCAPE '\\'"))
        assertEquals("%100\\%\\_\\\\%", spec.bindArgs.first())
    }

    @Test
    fun `fts enabled mode falls back cleanly to like query when only operators remain`() {
        val spec = MediaRepositoryImpl.buildSearchSqlSpec(
            rawQuery = "***():^-",
            ftsReady = true,
        )

        assertFalse(spec.sql.contains("media_fts"))
        assertEquals(5, spec.bindArgs.size)
        assertEquals("%***():^-%", spec.bindArgs.first())
    }

    @Test
    fun `fts5 operator tokens are quoted so uppercase AND OR NOT cannot break MATCH`() {
        val andSpec = MediaRepositoryImpl.buildSearchSqlSpec(rawQuery = "AND", ftsReady = true)
        assertTrue(andSpec.usesFts)
        assertEquals(listOf("\"AND\"*"), andSpec.bindArgs)

        val phraseSpec = MediaRepositoryImpl.buildSearchSqlSpec(
            rawQuery = "hello OR world",
            ftsReady = true,
        )
        assertEquals(listOf("hello* AND \"OR\"* AND world*"), phraseSpec.bindArgs)

        val notSpec = MediaRepositoryImpl.buildSearchSqlSpec(rawQuery = "NOT", ftsReady = true)
        assertEquals(listOf("\"NOT\"*"), notSpec.bindArgs)

        // Punctuation is stripped before the operator check, so this becomes AND too.
        val mergedSpec = MediaRepositoryImpl.buildSearchSqlSpec(rawQuery = "A-N-D", ftsReady = true)
        assertEquals(listOf("\"AND\"*"), mergedSpec.bindArgs)

        // Lowercase and/or/not are ordinary FTS5 terms and stay bare prefix tokens.
        val lowerSpec = MediaRepositoryImpl.buildSearchSqlSpec(rawQuery = "and", ftsReady = true)
        assertEquals(listOf("and*"), lowerSpec.bindArgs)
    }

    @Test
    fun `like fallback spec matches the query the builder falls back to`() {
        val fallback = MediaRepositoryImpl.buildSearchSqlSpec(
            rawQuery = "hangzhou sunset",
            ftsReady = false,
        )
        val like = MediaRepositoryImpl.buildLikeSearchSqlSpec("hangzhou sunset")

        assertFalse(like.usesFts)
        assertEquals(fallback.sql, like.sql)
        assertEquals(fallback.bindArgs, like.bindArgs)
    }
}
