package io.github.wg2038.qinggallery.domain.usecase

/**
 * Pure 64-bit Difference Hash (dHash) implementation operating on a 9x8 luminance matrix
 * for ultra-fast burst-stack similarity and duplicate detection.
 */
object PerceptualHash {

    const val GRID_WIDTH = 9
    const val GRID_HEIGHT = 8
    const val DEFAULT_STACK_HAMMING_THRESHOLD = 12
    const val DEFAULT_DUPLICATE_HAMMING_THRESHOLD = 8

    /**
     * Computes a 64-bit dHash from row-major luminance values of size `9 * 8 = 72`.
     */
    fun computeDHashFromLuma(luma9x8: IntArray): Long {
        require(luma9x8.size >= GRID_WIDTH * GRID_HEIGHT) {
            "Expected at least ${GRID_WIDTH * GRID_HEIGHT} luminance samples, got ${luma9x8.size}"
        }
        var hash = 0L
        var bitIndex = 0
        for (y in 0 until GRID_HEIGHT) {
            val rowOffset = y * GRID_WIDTH
            for (x in 0 until GRID_WIDTH - 1) {
                if (luma9x8[rowOffset + x] > luma9x8[rowOffset + x + 1]) {
                    hash = hash or (1L shl bitIndex)
                }
                bitIndex++
            }
        }
        return hash
    }

    /**
     * Computes a 64-bit dHash directly from ARGB pixels of arbitrary dimensions (`width >= 9`, `height >= 8`)
     * via area/nearest-grid bilinear sampling.
     */
    fun computeDHashFromArgb(pixels: IntArray, width: Int, height: Int): Long {
        require(width > 0 && height > 0 && pixels.size >= width * height) {
            "Invalid pixel buffer: ${width}x${height}, len=${pixels.size}"
        }
        val luma = IntArray(GRID_WIDTH * GRID_HEIGHT)
        for (gy in 0 until GRID_HEIGHT) {
            val py = ((gy + 0.5) * height / GRID_HEIGHT).toInt().coerceIn(0, height - 1)
            for (gx in 0 until GRID_WIDTH) {
                val px = ((gx + 0.5) * width / GRID_WIDTH).toInt().coerceIn(0, width - 1)
                val argb = pixels[py * width + px]
                val r = (argb ushr 16) and 0xFF
                val g = (argb ushr 8) and 0xFF
                val b = argb and 0xFF
                // ITU-R BT.601 integer approximation
                luma[gy * GRID_WIDTH + gx] = (77 * r + 150 * g + 29 * b) ushr 8
            }
        }
        return computeDHashFromLuma(luma)
    }

    fun hammingDistance(hashA: Long, hashB: Long): Int =
        java.lang.Long.bitCount(hashA xor hashB)

    fun areSimilar(
        hashA: Long,
        hashB: Long,
        maxDistance: Int = DEFAULT_STACK_HAMMING_THRESHOLD,
    ): Boolean = hammingDistance(hashA, hashB) <= maxDistance
}
