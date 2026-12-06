package io.github.wg2038.qinggallery.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Hardware/OS-backed key provider generating a 256-bit Data Encryption Key (DEK) sealed
 * with an AndroidKeyStore AES-GCM master key (`qing_vault_master_key`).
 */
open class KeystoreVaultKeyProvider(
    private val context: Context,
) {
    private val lock = Any()
    @Volatile
    private var cachedDek: SecretKey? = null

    open fun getOrCreateVaultKey(): SecretKey {
        cachedDek?.let { return it }
        synchronized(lock) {
            cachedDek?.let { return it }
            val vaultDir = File(context.filesDir, "locked_vault").apply { mkdirs() }
            val dekFile = File(vaultDir, DEK_FILE_NAME)
            val masterKey = getOrCreateMasterKey()

            val dek = if (dekFile.exists() && dekFile.length() > 16L) {
                unwrapDek(dekFile.readBytes(), masterKey)
            } else {
                createAndPersistDek(dekFile, masterKey)
            }
            cachedDek = dek
            return dek
        }
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(MASTER_KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            MASTER_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    private fun createAndPersistDek(dekFile: File, masterKey: SecretKey): SecretKey {
        val keyGen = KeyGenerator.getInstance("AES")
        keyGen.init(256)
        val rawDek = keyGen.generateKey().encoded

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, masterKey)
        val iv = cipher.iv
        val sealed = cipher.doFinal(rawDek)

        val payload = ByteBuffer.allocate(4 + iv.size + sealed.size).apply {
            putInt(iv.size)
            put(iv)
            put(sealed)
        }.array()
        dekFile.writeBytes(payload)
        return SecretKeySpec(rawDek, "AES")
    }

    private fun unwrapDek(payload: ByteArray, masterKey: SecretKey): SecretKey {
        val buf = ByteBuffer.wrap(payload)
        val ivLen = buf.int
        require(ivLen in 12..32 && payload.size > 4 + ivLen) { "Corrupt vault key wrapper" }
        val iv = ByteArray(ivLen)
        buf.get(iv)
        val sealed = ByteArray(buf.remaining())
        buf.get(sealed)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, masterKey, GCMParameterSpec(128, iv))
        val rawDek = cipher.doFinal(sealed)
        return SecretKeySpec(rawDek, "AES")
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val MASTER_KEY_ALIAS = "qing_vault_master_key"
        const val DEK_FILE_NAME = "vault_dek.bin"
    }
}
