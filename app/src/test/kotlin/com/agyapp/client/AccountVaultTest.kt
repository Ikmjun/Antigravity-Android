package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccountVaultTest {

    @Test
    fun tokenHashIsStableAndDistinct() {
        val h1 = AccountVault.tokenHash("ya29.test_token_alpha")
        val h2 = AccountVault.tokenHash("ya29.test_token_alpha")
        val h3 = AccountVault.tokenHash("ya29.test_token_beta")
        assertEquals(h1, h2)
        assertNotEquals(h1, h3)
    }

    @Test
    fun repairJsonTrimsUpToThreeExtraBraces() {
        val valid = """{"access_token":"abc","nested":{"k":"v"}}"""
        assertEquals(valid, AccountVault.repairJsonTrailingBraces(valid))
        assertEquals(valid, AccountVault.repairJsonTrailingBraces("$valid}"))
        assertEquals(valid, AccountVault.repairJsonTrailingBraces("$valid}}"))
        assertEquals(valid, AccountVault.repairJsonTrailingBraces("$valid}}}"))
        assertNull(AccountVault.repairJsonTrailingBraces("$valid}}}}"))
        assertNull(AccountVault.repairJsonTrailingBraces("not-json"))
    }
}
