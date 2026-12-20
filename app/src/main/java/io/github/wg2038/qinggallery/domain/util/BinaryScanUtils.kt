package io.github.wg2038.qinggallery.domain.util

import java.io.InputStream

/** Finds the first occurrence of [needle] in [haystack] starting at [fromIndex], or `-1`. */
internal fun indexOfBytes(haystack: ByteArray, needle: ByteArray, fromIndex: Int = 0): Int {
    if (needle.isEmpty() || fromIndex < 0 || haystack.size < needle.size) return -1
    val limit = haystack.size - needle.size
    outer@ for (i in fromIndex..limit) {
        for (j in needle.indices) {
            if (haystack[i + j] != needle[j]) continue@outer
        }
        return i
    }
    return -1
}

/** Advances [input] by exactly [count] bytes, returning `false` if EOF is reached early. */
internal fun skipExactly(input: InputStream, count: Long): Boolean {
    var remaining = count
    while (remaining > 0L) {
        val skipped = input.skip(remaining)
        if (skipped > 0L) {
            remaining -= skipped
        } else {
            if (input.read() < 0) return false
            remaining--
        }
    }
    return true
}
