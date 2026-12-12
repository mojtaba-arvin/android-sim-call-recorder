package com.mojtaba.simcallrecorder.ghif

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class GhifSessionStoreTest {
    @Test
    fun tokensAreEncryptedAtRestAndCanBeCleared() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("ghif_session_v1", Context.MODE_PRIVATE).edit().clear().commit()
        val store = GhifSessionStore(context, TestCipher())
        val tokens = GhifTokens("access-secret", "abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG", "Bearer", "2026-12-12T12:15:00Z")

        store.save(tokens)

        val stored = context.getSharedPreferences("ghif_session_v1", Context.MODE_PRIVATE)
            .getString("encrypted_token_set", null)
        assertNotNull(stored)
        assertFalse(stored!!.contains("access-secret"))
        assertEquals(tokens, store.read())
        store.clear()
        assertNull(store.read())
    }

    @Test
    fun corruptedCiphertextIsDiscarded() {
        val context = RuntimeEnvironment.getApplication()
        val preferences = context.getSharedPreferences("ghif_session_v1", Context.MODE_PRIVATE)
        preferences.edit().putString("encrypted_token_set", "not-base64-session").commit()
        val store = GhifSessionStore(context, TestCipher())

        assertNull(store.read())
        assertNull(preferences.getString("encrypted_token_set", null))
    }

    @Test
    fun installationIdentityIsRandomAndStableAcrossInstances() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("ghif_installation_v1", Context.MODE_PRIVATE).edit().clear().commit()
        val first = GhifInstallationIdentity(context).getOrCreate()
        val second = GhifInstallationIdentity(context).getOrCreate()

        assertEquals(first, second)
        assertTrue(first.matches(Regex("^[0-9a-fA-F-]{36}$")))
        assertNotEquals(android.os.Build.SERIAL, first)
    }

    private class TestCipher : GhifAeadCipher {
        private val key = SecretKeySpec(ByteArray(16) { (it + 1).toByte() }, "AES")

        override fun encrypt(plaintext: ByteArray): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val encrypted = cipher.doFinal(plaintext)
            return ByteBuffer.allocate(cipher.iv.size + encrypted.size).put(cipher.iv).put(encrypted).array()
        }

        override fun decrypt(ciphertext: ByteArray): ByteArray {
            val buffer = ByteBuffer.wrap(ciphertext)
            val iv = ByteArray(12)
            buffer.get(iv)
            val encrypted = ByteArray(buffer.remaining())
            buffer.get(encrypted)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            return cipher.doFinal(encrypted)
        }
    }
}
