package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SecretStoreTest {
    @Test
    fun parseEncryptedPayload_rejectsNonPrefixed() {
        assertNull(SecretStore.parseEncryptedPayload(""))
        assertNull(SecretStore.parseEncryptedPayload("sk-plaintext"))
        assertNull(SecretStore.parseEncryptedPayload("enc0:abc"))
    }

    @Test
    fun parseEncryptedPayload_rejectsMalformed() {
        assertNull(SecretStore.parseEncryptedPayload("enc1:"))
        assertNull(SecretStore.parseEncryptedPayload("enc1:!!!not-base64!!!"))
    }

    @Test
    fun encrypt_returnsNullWhenKeystoreUnavailable() {
        // JVM 单测无 Android Keystore：加密失败返回 null，不再回落明文
        val plain = "sk-test-123"
        assertNull(SecretStore.encrypt(null as android.content.Context?, plain))
        assertEquals("", SecretStore.encrypt(null as android.content.Context?, ""))
    }

    @Test
    fun decrypt_passesThroughEmptyAndPlain() {
        assertEquals("", SecretStore.decrypt(null as android.content.Context?, ""))
        assertEquals("sk-plain", SecretStore.decrypt(null as android.content.Context?, "sk-plain"))
    }

    @Test
    fun decrypt_malformedPrefixFallsBackToOriginal() {
        // 短/非 base64 的 enc1: 前缀更像用户明文，原样返回而不是当密文失败清空
        assertEquals("enc1:abc", SecretStore.decrypt(null as android.content.Context?, "enc1:abc"))
        assertEquals("enc1:", SecretStore.decrypt(null as android.content.Context?, "enc1:"))
    }
}
