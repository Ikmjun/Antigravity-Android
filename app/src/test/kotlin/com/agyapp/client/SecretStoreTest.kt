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
    fun encrypt_fallsBackToPlainWhenKeystoreUnavailable() {
        // JVM 单测无 Android Keystore，加密失败按约定回落明文
        val plain = "sk-test-123"
        assertEquals(plain, SecretStore.encrypt(null as android.content.Context?, plain))
    }

    @Test
    fun decrypt_passesThroughEmptyAndPlain() {
        assertEquals("", SecretStore.decrypt(null as android.content.Context?, ""))
        assertEquals("sk-plain", SecretStore.decrypt(null as android.content.Context?, "sk-plain"))
    }

    @Test
    fun decrypt_corruptEncryptedReturnsEmpty() {
        assertEquals("", SecretStore.decrypt(null as android.content.Context?, "enc1:abc"))
        assertEquals("", SecretStore.decrypt(null as android.content.Context?, "enc1:"))
    }
}
