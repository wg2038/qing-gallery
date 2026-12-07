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
    fun `fts enabled mode sanitizes tokens and includes match plus like fallback`() {
        val spec = MediaRepositoryImpl.buildSearchSqlSpec(
            rawQuery = "trip* (2025)",
            ftsReady = true,
        )

        assertTrue(spec.sql.contains("media_fts MATCH ?"))
        assertEquals("trip* AND 2025*", spec.bindArgs.first())
        assertEquals(6, spec.bindArgs.size)
        assertEquals("%trip* (2025)%", spec.bindArgs[1])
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
}
