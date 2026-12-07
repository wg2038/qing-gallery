package io.github.wg2038.qinggallery.data.vault

import java.io.IOException

/**
 * Raised when the encrypted vault index exists but cannot be read back.
 *
 * Mutation paths surface this instead of assuming an empty inventory, so a damaged or
 * partially rewritten index can never be silently replaced.
 */
class VaultIndexCorruptException(message: String) : IOException(message)
