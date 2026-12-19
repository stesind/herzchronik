package de.herzchronik.data

import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Ausnahme bei falschem Backup-Passwort oder manipulierten/beschädigten verschlüsselten Daten. */
class BackupDecryptionException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Optionale Passwort-Verschlüsselung für HerzChronik-Backups:
 * - Schlüsselableitung: PBKDF2WithHmacSHA256 (210.000 Iterationen, 16-Byte Salt, 256-Bit Schlüssel)
 * - Verschlüsselung: AES-256-GCM (12-Byte zufälliger IV, 128-Bit Authentifizierungs-Tag)
 *
 * Das Ergebnis ist ein selbsterklärender JSON-Umschlag, sodass beim Wiederherstellen sofort
 * erkannt wird, ob ein Passwort erforderlich ist.
 */
object BackupCrypto {

    private const val KDF_ALG = "PBKDF2WithHmacSHA256"
    private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val CIPHER_LABEL = "AES-256-GCM"
    private const val DEFAULT_ITERATIONS = 210_000
    private const val MIN_ITERATIONS = 10_000
    private const val MAX_ITERATIONS = 2_000_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128

    fun isEncryptedEnvelope(jsonText: String): Boolean {
        val obj = runCatching { SimpleJson.parseObject(jsonText) }.getOrNull() ?: return false
        return obj["encrypted"] == true
    }

    fun encrypt(plaintextJson: String, password: CharArray, iterations: Int = DEFAULT_ITERATIONS): String {
        require(password.isNotEmpty()) { "Password must not be empty" }
        val rng = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(rng::nextBytes)
        val iv = ByteArray(IV_BYTES).also(rng::nextBytes)
        val key = deriveKey(password, salt, iterations)
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintextJson.toByteArray(Charsets.UTF_8))

        val b64 = Base64.getEncoder()
        val envelope = linkedMapOf<String, Any?>(
            "app" to "HerzChronik",
            "encrypted" to true,
            "kdf" to KDF_ALG,
            "iterations" to iterations,
            "cipher" to CIPHER_LABEL,
            "salt" to b64.encodeToString(salt),
            "iv" to b64.encodeToString(iv),
            "ciphertext" to b64.encodeToString(ciphertext),
        )
        return SimpleJson.encode(envelope)
    }

    fun decrypt(envelopeJson: String, password: CharArray): String {
        val obj = try {
            SimpleJson.parseObject(envelopeJson)
        } catch (e: Exception) {
            throw BackupDecryptionException("Invalid encrypted backup format", e)
        }
        if (obj["encrypted"] != true) {
            throw BackupDecryptionException("Backup is not encrypted")
        }
        val kdf = obj["kdf"] as? String
        if (kdf != KDF_ALG) {
            throw BackupDecryptionException("Unsupported KDF: $kdf")
        }
        val iterations = (obj["iterations"] as? Number)?.toInt()
            ?: throw BackupDecryptionException("Missing iterations")
        if (iterations !in MIN_ITERATIONS..MAX_ITERATIONS) {
            throw BackupDecryptionException("Invalid iteration count: $iterations")
        }
        val b64 = Base64.getDecoder()
        val salt = (obj["salt"] as? String)?.let { runCatching { b64.decode(it) }.getOrNull() }
            ?: throw BackupDecryptionException("Invalid salt")
        val iv = (obj["iv"] as? String)?.let { runCatching { b64.decode(it) }.getOrNull() }
            ?: throw BackupDecryptionException("Invalid IV")
        val ciphertext = (obj["ciphertext"] as? String)?.let { runCatching { b64.decode(it) }.getOrNull() }
            ?: throw BackupDecryptionException("Invalid ciphertext")

        return try {
            val key = deriveKey(password, salt, iterations)
            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (e: AEADBadTagException) {
            throw BackupDecryptionException("Wrong password or corrupted backup", e)
        } catch (e: GeneralSecurityException) {
            throw BackupDecryptionException("Decryption failed", e)
        }
    }

    private fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, KEY_BITS)
        return try {
            val bytes = SecretKeyFactory.getInstance(KDF_ALG).generateSecret(spec).encoded
            SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
