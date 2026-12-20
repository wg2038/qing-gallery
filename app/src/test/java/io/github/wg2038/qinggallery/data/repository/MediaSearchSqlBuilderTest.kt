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
        // Each word gets its own five-field OR group, ANDed with the others.
        assertEquals(10, spec.bindArgs.size)
        assertEquals("%hangzhou%", spec.bindArgs.first())
        assertEquals("%hangzhou%", spec.bindArgs[4])
        assertEquals("%sunset%", spec.bindArgs[5])
        assertEquals("%sunset%", spec.bindArgs.last())
        assertTrue(spec.sql.contains("AND (m.displayName LIKE ?"))
    }

    @Test
    fun `hyphenated and apostrophe tokens split into index tokens instead of merging`() {
        val hyphenSpec = MediaRepositoryImpl.buildSearchSqlSpec(
            rawQuery = "hello-world",
            ftsReady = true,
        )
        assertTrue(hyphenSpec.usesFts)
        assertEquals(listOf("hello* AND world*"), hyphenSpec.bindArgs)

        val dateSpec = MediaRepositoryImpl.buildSearchSqlSpec(
            rawQuery = "2024-01",
            ftsReady = true,
        )
        assertEquals(listOf("2024* AND 01*"), dateSpec.bindArgs)

        val apostropheSpec = MediaRepositoryImpl.buildSearchSqlSpec(
            rawQuery = "don't",
            ftsReady = true,
        )
        assertEquals(listOf("don* AND t*"), apostropheSpec.bindArgs)
    }

    @Test
    fun `multi word like queries bind one pattern group per word`() {
        val spec = MediaRepositoryImpl.buildSearchSqlSpec(
            rawQuery = "北京 天安门",
            ftsReady = true,
        )

        assertFalse(spec.usesFts)
        assertEquals(10, spec.bindArgs.size)
        assertEquals("%北京%", spec.bindArgs.first())
        assertEquals("%天安门%", spec.bindArgs.last())
        assertTrue(spec.sql.contains(") AND (m.displayName LIKE ?"))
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
    fun `containsCjkText detects supplementary-plane CJK extension characters`() {
        // U+20000 and U+2A6DF live in CJK Extension B: stored as UTF-16
        // surrogate pairs, so a per-Char code check can never reach them.
        assertTrue(MediaRepositoryImpl.containsCjkText(String(Character.toChars(0x20000))))
        assertTrue(MediaRepositoryImpl.containsCjkText(String(Character.toChars(0x2A6DF))))
        assertTrue(MediaRepositoryImpl.containsCjkText("photo-" + String(Character.toChars(0x20000))))
        // BMP ranges still detected.
        assertTrue(MediaRepositoryImpl.containsCjkText("\u9FFF"))
        assertTrue(MediaRepositoryImpl.containsCjkText("\uD7AF"))
        // Non-CJK supplementary characters are not misclassified.
        assertFalse(MediaRepositoryImpl.containsCjkText(String(Character.toChars(0x1F600))))
        assertFalse(MediaRepositoryImpl.containsCjkText("plain ascii name 2024"))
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
    fun `fts operator tokens are lowercased so uppercase AND OR NOT NEAR work on both FTS4 and FTS5`() {
        val andSpec = MediaRepositoryImpl.buildSearchSqlSpec(rawQuery = "AND", ftsReady = true)
        assertTrue(andSpec.usesFts)
        assertEquals(listOf("and*"), andSpec.bindArgs)

        val phraseSpec = MediaRepositoryImpl.buildSearchSqlSpec(
            rawQuery = "hello OR world",
            ftsReady = true,
        )
        assertEquals(listOf("hello* AND or* AND world*"), phraseSpec.bindArgs)

        val notSpec = MediaRepositoryImpl.buildSearchSqlSpec(rawQuery = "NOT", ftsReady = true)
        assertEquals(listOf("not*"), notSpec.bindArgs)

        val nearSpec = MediaRepositoryImpl.buildSearchSqlSpec(rawQuery = "NEAR", ftsReady = true)
        assertEquals(listOf("near*"), nearSpec.bindArgs)

        // Hyphens become token boundaries, so this can no longer merge into AND.
        val mergedSpec = MediaRepositoryImpl.buildSearchSqlSpec(rawQuery = "A-N-D", ftsReady = true)
        assertEquals(listOf("A* AND N* AND D*"), mergedSpec.bindArgs)

        // Lowercase and/or/not/near are ordinary terms and stay bare prefix tokens.
        val lowerSpec = MediaRepositoryImpl.buildSearchSqlSpec(rawQuery = "and", ftsReady = true)
        assertEquals(listOf("and*"), lowerSpec.bindArgs)
    }

    @Test
    fun `like search caps distinct tokens at sixteen`() {
        val manyTokens = (1..40).joinToString(" ") { "token$it" } + " token1 token2"
        val capped = MediaRepositoryImpl.buildLikeSearchSqlSpec(manyTokens)

        // 16 tokens x 5 LIKE fields each; duplicates collapsed before the cap.
        assertEquals(16 * 5, capped.bindArgs.size)
        assertEquals("%token1%", capped.bindArgs.first())
        assertEquals("%token16%", capped.bindArgs[15 * 5])

        val repeated = MediaRepositoryImpl.buildLikeSearchSqlSpec("repeat repeat repeat other")
        assertEquals(10, repeated.bindArgs.size)
        assertEquals("%repeat%", repeated.bindArgs.first())
        assertEquals("%other%", repeated.bindArgs[5])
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

    @Test
    fun `search sql builders exclude hidden bucket ids in both fts and like modes`() {
        val hidden = setOf(30L, 10L)
        val ftsSpec = MediaRepositoryImpl.buildSearchSqlSpec(
            rawQuery = "sunset",
            ftsReady = true,
            hiddenBucketIds = hidden,
        )
        assertTrue(ftsSpec.usesFts)
        assertTrue(ftsSpec.sql.contains("m.bucketId NOT IN (?, ?)"))
        assertEquals(listOf(10L, 30L, "sunset*"), ftsSpec.bindArgs)

        val likeSpec = MediaRepositoryImpl.buildLikeSearchSqlSpec(
            rawQuery = "杭州",
            hiddenBucketIds = hidden,
        )
        assertFalse(likeSpec.usesFts)
        assertTrue(likeSpec.sql.contains("m.bucketId NOT IN (?, ?)"))
        assertEquals(10L, likeSpec.bindArgs[0])
        assertEquals(30L, likeSpec.bindArgs[1])
        assertEquals("%杭州%", likeSpec.bindArgs[2])
        assertEquals(7, likeSpec.bindArgs.size)
        assertFalse(ftsSpec.filterHiddenInMemory)
        assertFalse(likeSpec.filterHiddenInMemory)
    }

    @Test
    fun `search sql builders switch to in-memory hidden filtering when over bind arg threshold`() {
        val manyHidden = (1L..605L).toSet()

        val ftsSpec = MediaRepositoryImpl.buildSearchSqlSpec(
            rawQuery = "sunset",
            ftsReady = true,
            hiddenBucketIds = manyHidden,
        )
        assertTrue(ftsSpec.usesFts)
        assertTrue(ftsSpec.filterHiddenInMemory)
        assertFalse(ftsSpec.sql.contains("NOT IN"))
        assertEquals(listOf("sunset*"), ftsSpec.bindArgs)

        val likeSpec = MediaRepositoryImpl.buildLikeSearchSqlSpec(
            rawQuery = "杭州",
            hiddenBucketIds = manyHidden,
        )
        assertFalse(likeSpec.usesFts)
        assertTrue(likeSpec.filterHiddenInMemory)
        assertFalse(likeSpec.sql.contains("NOT IN"))
        assertEquals(5, likeSpec.bindArgs.size)
        assertEquals("%杭州%", likeSpec.bindArgs.first())
    }
}
