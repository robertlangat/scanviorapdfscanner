package com.mobitechtechnologies.scanviora.security

import java.io.File
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password-based encryption for locked documents.
 * Key: PBKDF2-HMAC-SHA256 (210k iterations, 128-bit salt) -> AES-256-GCM.
 * File format: 12-byte IV followed by ciphertext+tag.
 */
object Crypto {
    private const val ITERATIONS = 210_000
    private val random = SecureRandom()
    private val VERIFIER_PLAINTEXT = "scanviora-lock-v1".toByteArray()

    fun newSalt(): ByteArray = ByteArray(16).also { random.nextBytes(it) }

    fun deriveKey(password: CharArray, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(bytes, "AES")
    }

    fun encrypt(key: SecretKey, plain: ByteArray): ByteArray {
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        return iv + c.doFinal(plain)
    }

    fun decrypt(key: SecretKey, data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, data, 0, 12))
        return c.doFinal(data, 12, data.size - 12)
    }

    fun makeVerifier(key: SecretKey): String = b64(encrypt(key, VERIFIER_PLAINTEXT))

    fun checkVerifier(key: SecretKey, verifier: String): Boolean =
        runCatching { decrypt(key, unb64(verifier)).contentEquals(VERIFIER_PLAINTEXT) }.getOrDefault(false)

    fun encryptFile(key: SecretKey, src: File, dst: File) { dst.writeBytes(encrypt(key, src.readBytes())) }
    fun decryptFile(key: SecretKey, src: File, dst: File) { dst.writeBytes(decrypt(key, src.readBytes())) }

    fun b64(b: ByteArray): String = Base64.getEncoder().encodeToString(b)
    fun unb64(s: String): ByteArray = Base64.getDecoder().decode(s)
}
