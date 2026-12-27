package com.agyapp.client

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * API Key 等敏感字符串的本地加密存储（Android Keystore AES-256-GCM）。
 *
 * 存储格式：`enc1:` + Base64(12 字节 IV + GCM 密文/标签)。
 * 兼容旧明文：不带 `enc1:` 前缀的值原样返回；解密失败返回空串；加密失败回落明文。
 */
object SecretStore {
    internal const val PREFIX = "enc1:"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "agy_provider_secret"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    /** 加密返回 `enc1:` 密文；失败返回 null（绝不回落明文）。 */
    @Suppress("UNUSED_PARAMETER")
    fun encrypt(ctx: Context?, plain: String): String? {
        if (plain.isEmpty()) return plain
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val out = ByteArray(iv.size + ct.size)
            System.arraycopy(iv, 0, out, 0, iv.size)
            System.arraycopy(ct, 0, out, iv.size, ct.size)
            PREFIX + Base64.encodeToString(out, Base64.NO_WRAP)
        }.getOrNull()
    }

    @Suppress("UNUSED_PARAMETER")
    fun decrypt(ctx: Context?, stored: String): String {
        if (stored.isEmpty()) return stored
        if (!stored.startsWith(PREFIX)) return stored
        val payload = parseEncryptedPayload(stored)
        if (payload == null) {
            // 格式不像密文：可能是恰好以 enc1: 开头的用户明文，原样返回
            val decodedSize = runCatching {
                Base64.decode(stored.removePrefix(PREFIX), Base64.NO_WRAP).size
            }.getOrDefault(-1)
            return if (decodedSize >= IV_BYTES + 16) "" else stored
        }
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, payload.first))
            String(cipher.doFinal(payload.second), Charsets.UTF_8)
        }.getOrDefault("")
    }

    /** 解析 `enc1:` 载荷为 (IV, 密文)；格式非法返回 null。 */
    fun parseEncryptedPayload(stored: String): Pair<ByteArray, ByteArray>? {
        if (!stored.startsWith(PREFIX)) return null
        val decoded = runCatching {
            Base64.decode(stored.removePrefix(PREFIX), Base64.NO_WRAP)
        }.getOrNull() ?: return null
        if (decoded.size < IV_BYTES + 16) return null
        return decoded.copyOfRange(0, IV_BYTES) to decoded.copyOfRange(IV_BYTES, decoded.size)
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }
}
