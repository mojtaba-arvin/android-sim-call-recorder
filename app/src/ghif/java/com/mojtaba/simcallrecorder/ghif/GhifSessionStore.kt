package com.mojtaba.simcallrecorder.ghif

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.time.Instant
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal interface GhifTokenStore {
    fun read(): GhifTokens?
    fun save(tokens: GhifTokens)
    fun clear()
}

internal interface GhifAeadCipher {
    fun encrypt(plaintext: ByteArray): ByteArray
    fun decrypt(ciphertext: ByteArray): ByteArray
}

internal class AndroidKeystoreGhifCipher(
    private val alias: String = KEY_ALIAS,
) : GhifAeadCipher {
    override fun encrypt(plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(plaintext)
        return ByteBuffer.allocate(cipher.iv.size + encrypted.size)
            .put(cipher.iv)
            .put(encrypted)
            .array()
    }

    override fun decrypt(ciphertext: ByteArray): ByteArray {
        if (ciphertext.size <= IV_LENGTH) throw IllegalArgumentException("Encrypted session is truncated.")
        val buffer = ByteBuffer.wrap(ciphertext)
        val iv = ByteArray(IV_LENGTH)
        buffer.get(iv)
        val encrypted = ByteArray(buffer.remaining())
        buffer.get(encrypted)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_LENGTH_BITS, iv))
        return cipher.doFinal(encrypted)
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = store.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "ghif_session_tokens_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
        const val TAG_LENGTH_BITS = 128
    }
}

internal class GhifSessionStore(
    context: Context,
    private val cipher: GhifAeadCipher = AndroidKeystoreGhifCipher(),
) : GhifTokenStore {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    override fun read(): GhifTokens? {
        val encoded = preferences.getString(ENCRYPTED_TOKENS, null) ?: return null
        return try {
            val encrypted = Base64.decode(encoded, Base64.NO_WRAP)
            val json = JSONObject(String(cipher.decrypt(encrypted), StandardCharsets.UTF_8))
            GhifTokens(
                accessToken = json.getString("access_token"),
                refreshToken = json.getString("refresh_token"),
                tokenType = json.getString("token_type"),
                expiresAt = json.getString("expires_at"),
            )
        } catch (_: Exception) {
            clear()
            null
        }
    }

    override fun save(tokens: GhifTokens) {
        require(tokens.accessToken.isNotBlank() && tokens.refreshToken.length >= 32 && tokens.tokenType == "Bearer")
        val json = JSONObject()
            .put("access_token", tokens.accessToken)
            .put("refresh_token", tokens.refreshToken)
            .put("token_type", tokens.tokenType)
            .put("expires_at", tokens.expiresAt)
        val encrypted = cipher.encrypt(json.toString().toByteArray(StandardCharsets.UTF_8))
        val stored = preferences.edit()
            .putString(ENCRYPTED_TOKENS, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .commit()
        if (!stored) throw IllegalStateException("Unable to persist encrypted Ghif session.")
    }

    override fun clear() {
        if (!preferences.edit().remove(ENCRYPTED_TOKENS).commit()) {
            throw IllegalStateException("Unable to clear local Ghif session.")
        }
    }

    private companion object {
        const val PREFERENCES = "ghif_session_v1"
        const val ENCRYPTED_TOKENS = "encrypted_token_set"
    }
}

internal class GhifInstallationIdentity(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    @Synchronized
    fun getOrCreate(): String {
        preferences.getString(CLIENT_DEVICE_ID, null)?.let { existing ->
            if (existing.isNotBlank()) return existing
        }
        val generated = UUID.randomUUID().toString()
        if (!preferences.edit().putString(CLIENT_DEVICE_ID, generated).commit()) {
            throw IllegalStateException("Unable to persist Ghif installation identity.")
        }
        return generated
    }

    private companion object {
        const val PREFERENCES = "ghif_installation_v1"
        const val CLIENT_DEVICE_ID = "client_device_id"
    }
}

internal class GhifAuthRepository(
    private val api: GhifApi,
    private val tokenStore: GhifTokenStore,
    private val installationIdentity: GhifInstallationIdentity,
    private val telemetryQueue: GhifTelemetryQueue,
) {
    fun requestOtp(phone: String, region: String? = null): GhifOtpChallenge =
        api.requestOtp(phone, region)

    fun verifyOtp(challengeId: String, code: String, displayName: String): GhifTokens {
        val device = GhifDeviceInput(installationIdentity.getOrCreate(), displayName, "android")
        val tokens = api.verifyOtp(challengeId, code, device)
        telemetryQueue.discardPending()
        tokenStore.save(tokens)
        return tokens
    }

    fun refresh(): GhifTokens {
        val current = tokenStore.read() ?: run {
            telemetryQueue.discardPending()
            throw IllegalStateException("No Ghif session is stored.")
        }
        return try {
            api.refresh(current.refreshToken).also(tokenStore::save)
        } catch (failure: GhifApiException) {
            if (failure.statusCode == 400 || failure.statusCode == 401) {
                try {
                    tokenStore.clear()
                } finally {
                    telemetryQueue.discardPending()
                }
            }
            throw failure
        }
    }

    fun inspectSession(): GhifSessionProjection? {
        val current = tokenStore.read() ?: return null
        return api.inspectSession(current.accessToken)
    }

    fun registerCurrentDevice(displayName: String): GhifDevice {
        val current = tokenStore.read() ?: throw IllegalStateException("No Ghif session is stored.")
        return api.registerDevice(
            current.accessToken,
            GhifDeviceInput(installationIdentity.getOrCreate(), displayName, "android"),
        )
    }

    fun listDevices(): List<GhifDevice> {
        val current = tokenStore.read() ?: throw IllegalStateException("No Ghif session is stored.")
        return api.listDevices(current.accessToken)
    }

    fun revokeDevice(deviceId: String) {
        val current = tokenStore.read() ?: throw IllegalStateException("No Ghif session is stored.")
        api.revokeDevice(current.accessToken, deviceId)
    }

    fun currentAccessToken(): String {
        val current = tokenStore.read() ?: throw IllegalStateException("No Ghif session is stored.")
        val expiry = runCatching { Instant.parse(current.expiresAt) }.getOrNull()
        if (expiry == null || !expiry.isAfter(Instant.now().plusSeconds(30))) {
            return refresh().accessToken
        }
        return current.accessToken
    }

    fun refreshAccessToken(): String = refresh().accessToken

    fun logout() {
        val current = tokenStore.read() ?: run {
            telemetryQueue.discardPending()
            return
        }
        try {
            api.logout(current.accessToken)
        } finally {
            try {
                tokenStore.clear()
            } finally {
                telemetryQueue.discardPending()
            }
        }
    }
}
