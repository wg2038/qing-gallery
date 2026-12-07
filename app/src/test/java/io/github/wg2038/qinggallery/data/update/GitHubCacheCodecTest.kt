package io.github.wg2038.qinggallery.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubCacheCodecTest {

    @Test
    fun `cache without headers stores the raw body only`() {
        val encoded = GitHubCacheCodec.encode("""{"name":"v1"}""", etag = null, fetchedAtSeconds = 0L)
        assertEquals("""{"name":"v1"}""", encoded)

        val decoded = GitHubCacheCodec.decode(encoded)
        assertEquals("""{"name":"v1"}""", decoded?.text)
        assertNull(decoded?.etag)
        assertEquals(0L, decoded?.fetchedAtSeconds)
    }

    @Test
    fun `cache with headers round-trips the body byte for byte`() {
        val body = "{\n  \"message\": \"multi\\nline\"\n}"
        val encoded = GitHubCacheCodec.encode(body, etag = "W/\"abc123\"", fetchedAtSeconds = 1_796_665_700L)

        assertEquals("FETCHED:1796665700\nETAG:W/\"abc123\"\n$body", encoded)

        val decoded = GitHubCacheCodec.decode(encoded)
        assertEquals(body, decoded?.text)
        assertEquals("W/\"abc123\"", decoded?.etag)
        assertEquals(1_796_665_700L, decoded?.fetchedAtSeconds)
    }

    @Test
    fun `plain body written by an older version is readable and counts as never fetched`() {
        val legacy = """[{"sha":"deadbeef"}]"""
        val decoded = GitHubCacheCodec.decode(legacy)

        assertEquals(legacy, decoded?.text)
        assertNull(decoded?.etag)
        assertEquals(0L, decoded?.fetchedAtSeconds)
    }

    @Test
    fun `a header line without a body separator is treated as body`() {
        val decoded = GitHubCacheCodec.decode("ETAG:only-etag")

        assertEquals("ETAG:only-etag", decoded?.text)
        assertNull(decoded?.etag)
    }

    @Test
    fun `empty cache resolves to nothing`() {
        assertNull(GitHubCacheCodec.decode(null))
        assertNull(GitHubCacheCodec.decode(""))
    }

    @Test
    fun `rate limit state round-trips and validates`() {
        val state = GitHubRateLimitState(resetAtSeconds = 1_796_665_745L, remaining = 0)
        assertEquals(state, GitHubRateLimitState.parse(state.serialize()))

        assertNull(GitHubRateLimitState.parse(null))
        assertNull(GitHubRateLimitState.parse(""))
        assertNull(GitHubRateLimitState.parse("nonsense"))
        assertNull(GitHubRateLimitState.parse("0:0"))
        assertNull(GitHubRateLimitState.parse("123:-1"))
        assertNull(GitHubRateLimitState.parse("123:abc"))
    }

    @Test
    fun `exhausted quota blocks requests only until the advertised reset`() {
        val resetAt = 1_796_665_745L
        val exhausted = GitHubRateLimitState(resetAtSeconds = resetAt, remaining = 0)

        assertTrue(exhausted.isExhaustedAt(nowSeconds = resetAt - 60))
        assertFalse(exhausted.isExhaustedAt(nowSeconds = resetAt))
        assertFalse(exhausted.isExhaustedAt(nowSeconds = resetAt + 1))
        assertFalse(exhausted.copy(remaining = 12).isExhaustedAt(nowSeconds = resetAt - 60))
    }
}
