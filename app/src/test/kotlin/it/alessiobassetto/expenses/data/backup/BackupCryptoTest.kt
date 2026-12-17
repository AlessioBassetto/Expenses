package it.alessiobassetto.expenses.data.backup

import org.junit.Test
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackupCryptoTest {

    private val salt = ByteArray(16) { it.toByte() }

    @Test
    fun `PBKDF2 coincide con l'implementazione di riferimento della JVM`() {
        listOf("passwd", "una passphrase lunga 2026!", "x").forEach { password ->
            listOf(1, 2, 1_000, 4_096).forEach { iterations ->
                val reference = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(PBEKeySpec(password.toCharArray(), salt, iterations, 256))
                    .encoded
                assertContentEquals(
                    reference,
                    BackupCrypto.deriveKey(password.toCharArray(), salt, iterations),
                    "password=$password iterazioni=$iterations",
                )
            }
        }
    }

    @Test
    fun `la stessa passphrase con accenti composti o scomposti dà la stessa chiave`() {
        val composed = "perch\u00e9 caff\u00e8"
        val decomposed = "perche\u0301 caffe\u0300"
        assertContentEquals(
            BackupCrypto.deriveKey(composed.toCharArray(), salt, 1_000),
            BackupCrypto.deriveKey(decomposed.toCharArray(), salt, 1_000),
        )
    }

    @Test
    fun `cifra e decifra`() {
        val plain = "{\"ciao\": \"mondo àèìòù €\"}".encodeToByteArray()
        val encrypted = BackupCrypto.encrypt(plain, "passphrase!".toCharArray(), 1_000)
        assertTrue(BackupCrypto.isEncrypted(encrypted))
        assertFalse(BackupCrypto.isEncrypted(plain))
        assertContentEquals(plain, BackupCrypto.decrypt(encrypted, "passphrase!".toCharArray()))
    }

    @Test
    fun `due cifrature dello stesso contenuto sono diverse`() {
        val plain = ByteArray(100) { 7 }
        val a = BackupCrypto.encrypt(plain, "passphrase!".toCharArray(), 1_000, SecureRandom())
        val b = BackupCrypto.encrypt(plain, "passphrase!".toCharArray(), 1_000, SecureRandom())
        assertFalse(a.contentEquals(b))
    }

    @Test
    fun `iterazioni fuori intervallo rifiutate`() {
        assertFailsWith<IllegalArgumentException> { BackupCrypto.encrypt(ByteArray(1), "x".toCharArray(), 999) }
        assertFailsWith<IllegalArgumentException> { BackupCrypto.encrypt(ByteArray(1), CharArray(0), 1_000) }

        // Intestazione manomessa che chiede 1 sola iterazione.
        val encrypted = BackupCrypto.encrypt(ByteArray(10), "passphrase!".toCharArray(), 1_000)
        val tampered = encrypted.copyOf().also { it[5] = 0; it[6] = 0; it[7] = 0; it[8] = 1 }
        assertFailsWith<BackupException.WrongPassphraseOrCorrupted> {
            BackupCrypto.decrypt(tampered, "passphrase!".toCharArray())
        }
    }
}
