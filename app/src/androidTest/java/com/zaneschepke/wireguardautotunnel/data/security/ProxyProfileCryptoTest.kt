package com.zaneschepke.wireguardautotunnel.data.security

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProxyProfileCryptoTest {
    @Test
    fun encryptsAndDecryptsConfigurationUsingKeystore() {
        val crypto = AndroidKeystoreProxyProfileCrypto()
        val secret = "vless://user-id@example.invalid:443?security=reality#test-profile"

        val encrypted = crypto.encrypt(secret)

        assertNotEquals(secret, encrypted.ciphertext)
        assertFalse(encrypted.iv.isBlank())
        assertEquals(secret, crypto.decrypt(encrypted))
    }
}
