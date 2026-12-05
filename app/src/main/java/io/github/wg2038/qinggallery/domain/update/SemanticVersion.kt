package io.github.wg2038.qinggallery.domain.update

/**
 * Semantic version parser & comparator supporting tags like `v1.0.1`, `1.2.0-beta.1`,
 * and build suffixes like `1.0.0-debug`.
 */
data class SemanticVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: String? = null,
) : Comparable<SemanticVersion> {

    override fun compareTo(other: SemanticVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)

        val aPre = preRelease
        val bPre = other.preRelease
        if (aPre == null && bPre == null) return 0
        if (aPre == null) return 1
        if (bPre == null) return -1

        val aParts = aPre.split('.')
        val bParts = bPre.split('.')
        val count = maxOf(aParts.size, bParts.size)
        for (i in 0 until count) {
            val aPart = aParts.getOrNull(i) ?: return -1
            val bPart = bParts.getOrNull(i) ?: return 1
            val aNum = aPart.toIntOrNull()
            val bNum = bPart.toIntOrNull()
            val cmp = when {
                aNum != null && bNum != null -> aNum.compareTo(bNum)
                aNum != null -> -1
                bNum != null -> 1
                else -> aPart.compareTo(bPart, ignoreCase = true)
            }
            if (cmp != 0) return cmp
        }
        return 0
    }

    companion object {
        private val VERSION_REGEX = Regex("""^v?(\d+)(?:\.(\d+))?(?:\.(\d+))?(?:-([0-9A-Za-z.\-]+))?(?:\+.*)?$""")

        fun parse(raw: String): SemanticVersion? {
            val trimmed = raw.trim()
            val match = VERSION_REGEX.matchEntire(trimmed) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: 0
            val patch = match.groupValues[3].toIntOrNull() ?: 0
            val suffix = match.groupValues[4].takeIf { it.isNotBlank() }
                ?.takeUnless { it.equals("debug", ignoreCase = true) }
            return SemanticVersion(major = major, minor = minor, patch = patch, preRelease = suffix)
        }

        fun isNewer(remoteTag: String, currentVersion: String): Boolean {
            val remote = parse(remoteTag) ?: return false
            val current = parse(currentVersion) ?: return false
            return remote > current
        }
    }
}
