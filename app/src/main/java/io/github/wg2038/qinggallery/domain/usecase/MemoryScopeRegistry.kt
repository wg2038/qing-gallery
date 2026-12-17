package io.github.wg2038.qinggallery.domain.usecase

/**
 * Lightweight, process-local registry mapping a short scope key to an ordered list of media ids.
 *
 * Used by curated Memories collections and the viewer so a memory-scoped pager can resolve its
 * exact membership without putting potentially thousands of ids in a navigation route.
 */
class MemoryScopeRegistry(
    private val maxEntries: Int = MAX_ENTRIES,
) {
    private var sequence: Long = 0L
    private val scopes = object : LinkedHashMap<String, List<Long>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Long>>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun register(ids: List<Long>, key: String? = null): String {
        val resolvedKey = key?.takeIf { it.isNotBlank() } ?: "m${++sequence}"
        scopes[resolvedKey] = ids.toList()
        return resolvedKey
    }

    @Synchronized
    fun get(key: String): List<Long>? = scopes[key]

    @Synchronized
    fun clear() {
        scopes.clear()
    }

    private companion object {
        const val MAX_ENTRIES = 64
    }
}
