package it.alessiobassetto.expenses.data.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.Normalizer
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cifratura dei backup con passphrase.
 *
 * Formato del file (.expbak):
 * ```
 * "EXPB" (4 B) | versione (1 B) | iterazioni PBKDF2 (4 B, big-endian) | salt (16 B) | IV (12 B) | AES-256-GCM(gzip(JSON))
 * ```
 * - Chiave: PBKDF2-HMAC-SHA256(UTF-8(NFC(passphrase)), salt, iterazioni, 32 B). Implementato qui
 *   con Mac per avere una codifica della passphrase identica su telefono e PC.
 * - L'intestazione è autenticata (AAD): modificarne anche un solo byte rende il file illeggibile.
 * - GCM non distingue una passphrase errata da un file danneggiato: i due casi danno lo stesso errore.
 */
object BackupCrypto {

    private val MAGIC = byteArrayOf(0x45, 0x58, 0x50, 0x42) // "EXPB"
    private const val VERSION: Byte = 1

    /** Valore OWASP per PBKDF2-HMAC-SHA256: sul telefono richiede qualche secondo, ed è voluto. */
    const val DEFAULT_ITERATIONS = 600_000
    const val MIN_ITERATIONS = 1_000
    const val MAX_ITERATIONS = 10_000_000

    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BYTES = 32
    private const val TAG_BITS = 128
    private const val HEADER_BYTES = 4 + 1 + 4 + SALT_BYTES + IV_BYTES

    /** Protezione contro file che si "gonfiano" a dismisura una volta decompressi. */
    private const val MAX_PLAIN_BYTES = 256L * 1024 * 1024

    fun isEncrypted(bytes: ByteArray): Boolean =
        bytes.size >= MAGIC.size && MAGIC.indices.all { bytes[it] == MAGIC[it] }

    fun encrypt(
        plain: ByteArray,
        passphrase: CharArray,
        iterations: Int = DEFAULT_ITERATIONS,
        random: SecureRandom = SecureRandom(),
    ): ByteArray {
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) { "Iterazioni fuori intervallo: $iterations" }
        require(passphrase.isNotEmpty()) { "Passphrase vuota" }

        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val header = ByteBuffer.allocate(HEADER_BYTES)
            .put(MAGIC).put(VERSION).putInt(iterations).put(salt).put(iv)
            .array()

        val key = deriveKey(passphrase, salt, iterations)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(header)
            return header + cipher.doFinal(gzip(plain))
        } finally {
            key.fill(0)
        }
    }

    fun decrypt(container: ByteArray, passphrase: CharArray): ByteArray {
        if (!isEncrypted(container) || container.size < HEADER_BYTES + TAG_BITS / 8) {
            throw BackupException.NotABackup()
        }
        val buffer = ByteBuffer.wrap(container, MAGIC.size, HEADER_BYTES - MAGIC.size)
        val version = buffer.get()
        if (version != VERSION) throw BackupException.UnsupportedVersion(version.toInt(), VERSION.toInt())
        val iterations = buffer.int
        if (iterations !in MIN_ITERATIONS..MAX_ITERATIONS) throw BackupException.WrongPassphraseOrCorrupted()
        val salt = ByteArray(SALT_BYTES).also { buffer.get(it) }
        val iv = ByteArray(IV_BYTES).also { buffer.get(it) }

        val key = deriveKey(passphrase, salt, iterations)
        val compressed = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(container, 0, HEADER_BYTES)
            cipher.doFinal(container, HEADER_BYTES, container.size - HEADER_BYTES)
        } catch (_: GeneralSecurityException) {
            throw BackupException.WrongPassphraseOrCorrupted()
        } finally {
            key.fill(0)
        }
        return gunzip(compressed)
    }

    /** PBKDF2-HMAC-SHA256 (RFC 8018), una sola uscita da 32 byte. */
    internal fun deriveKey(passphrase: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val password = Normalizer.normalize(String(passphrase), Normalizer.Form.NFC).encodeToByteArray()
        try {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(password, "HmacSHA256"))
            mac.update(salt)
            mac.update(byteArrayOf(0, 0, 0, 1)) // indice del blocco: 1
            val u = mac.doFinal()
            val result = u.copyOf()
            repeat(iterations - 1) {
                mac.update(u)
                mac.doFinal(u, 0)
                for (i in result.indices) result[i] = (result[i].toInt() xor u[i].toInt()).toByte()
            }
            return result.copyOf(KEY_BYTES)
        } finally {
            password.fill(0)
        }
    }

    private fun gzip(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(data) }
        return out.toByteArray()
    }

    private fun gunzip(data: ByteArray): ByteArray = try {
        GZIPInputStream(ByteArrayInputStream(data)).use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > MAX_PLAIN_BYTES) throw BackupException.TooLarge()
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
    } catch (_: IOException) {
        throw BackupException.WrongPassphraseOrCorrupted()
    }
}
