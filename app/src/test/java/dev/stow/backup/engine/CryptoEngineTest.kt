package dev.stow.backup.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException

class CryptoEngineTest {

    @Test
    fun sha256_computesStandardDigest() {
        val digest = CryptoEngine.sha256("stow-archive".toByteArray(Charsets.UTF_8))
        assertEquals(64, digest.length)
        assertEquals(digest, CryptoEngine.sha256(ByteArrayInputStream("stow-archive".toByteArray(Charsets.UTF_8))))
    }

    @Test
    fun aes256Gcm_roundTripStream_matchesPlaintextAndHash() {
        val original = "Every photo, document, contact, and SMS verified byte for byte.\n".repeat(400)
            .toByteArray(Charsets.UTF_8)
        val pass = "archival-passphrase-2026".toCharArray()

        val encryptedOut = ByteArrayOutputStream()
        val (encLen, plainHashBefore) = CryptoEngine.encryptStreamAndHashPlaintext(
            ByteArrayInputStream(original),
            encryptedOut,
            pass
        )
        assertEquals(original.size.toLong(), encLen)
        val ciphertext = encryptedOut.toByteArray()
        assertTrue(ciphertext.size > original.size)

        val decryptedOut = ByteArrayOutputStream()
        val (decLen, plainHashAfter) = CryptoEngine.decryptStreamAndHash(
            ByteArrayInputStream(ciphertext),
            decryptedOut,
            pass
        )
        assertEquals(original.size.toLong(), decLen)
        assertEquals(plainHashBefore, plainHashAfter)
        assertArrayEquals(original, decryptedOut.toByteArray())
    }

    @Test(expected = IOException::class)
    fun aes256Gcm_wrongPassphrase_failsAuthentication() {
        val original = "Private backup payload".toByteArray(Charsets.UTF_8)
        val encrypted = CryptoEngine.encryptBytes(original, "correct-horse".toCharArray())
        CryptoEngine.decryptBytes(encrypted, "wrong-battery".toCharArray())
    }

    @Test
    fun rootDigest_isOrderIndependentAndDeterministic() {
        val a = CryptoEngine.computeRootDigest(listOf("b:222", "a:111", "c:333"))
        val b = CryptoEngine.computeRootDigest(listOf("c:333", "a:111", "b:222"))
        val c = CryptoEngine.computeRootDigest(listOf("c:333", "a:111", "b:999"))
        assertEquals(a, b)
        assertNotEquals(a, c)
    }
}
