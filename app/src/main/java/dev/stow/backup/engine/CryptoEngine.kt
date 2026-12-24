package dev.stow.backup.engine

import dev.stow.backup.R
import dev.stow.backup.util.tr
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object CryptoEngine {
    private val MAGIC = byteArrayOf('S'.code.toByte(), 'T'.code.toByte(), 'O'.code.toByte(), 'W'.code.toByte(), 1)
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val TAG_BITS = 128
    private const val KEY_BITS = 256
    private const val PBKDF2_ITERATIONS = 120_000
    private const val BUFFER_SIZE = 64 * 1024

    private val random = SecureRandom()

    fun sha256(input: InputStream, onBytesRead: ((Long) -> Unit)? = null): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_SIZE)
        var read: Int
        while (input.read(buffer).also { read = it } != -1) {
            digest.update(buffer, 0, read)
            onBytesRead?.invoke(read.toLong())
        }
        return digest.digest().toHexString()
    }

    fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(bytes).toHexString()
    }

    fun computeRootDigest(sortedHashes: List<String>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        for (h in sortedHashes.sorted()) {
            digest.update(h.toByteArray(Charsets.UTF_8))
            digest.update('\n'.code.toByte())
        }
        return digest.digest().toHexString()
    }

    /**
     * Copies plaintext stream to output while simultaneously computing the plaintext SHA-256.
     */
    fun copyAndHash(
        input: InputStream,
        output: OutputStream,
        onBytesCopied: ((Long) -> Unit)? = null
    ): Pair<Long, String> {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_SIZE)
        var total = 0L
        var read: Int
        while (input.read(buffer).also { read = it } != -1) {
            output.write(buffer, 0, read)
            digest.update(buffer, 0, read)
            total += read
            onBytesCopied?.invoke(read.toLong())
        }
        output.flush()
        return total to digest.digest().toHexString()
    }

    /**
     * Encrypts plaintext stream with AES-256-GCM (STOW1 header + salt + IV + ciphertext + GCM tag)
     * and returns (plaintextBytes, plaintextSha256).
     */
    fun encryptStreamAndHashPlaintext(
        input: InputStream,
        output: OutputStream,
        passphrase: CharArray,
        onBytesProcessed: ((Long) -> Unit)? = null
    ): Pair<Long, String> {
        val salt = ByteArray(SALT_LEN).also { random.nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { random.nextBytes(it) }
        val key = deriveKey(passphrase, salt)

        val dos = DataOutputStream(output)
        dos.write(MAGIC)
        dos.write(salt)
        dos.write(iv)
        dos.flush()

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))

        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_SIZE)
        var totalPlain = 0L

        val cos = CipherOutputStream(output, cipher)
        var read: Int
        while (input.read(buffer).also { read = it } != -1) {
            digest.update(buffer, 0, read)
            cos.write(buffer, 0, read)
            totalPlain += read
            onBytesProcessed?.invoke(read.toLong())
        }
        cos.flush()
        // Finalize GCM tag without closing underlying stream if caller manages close
        val finalBlock = runCatching { cipher.doFinal() }.getOrNull()
        if (finalBlock != null && finalBlock.isNotEmpty()) {
            output.write(finalBlock)
        }
        output.flush()
        return totalPlain to digest.digest().toHexString()
    }

    /**
     * Encrypts a byte array with AES-256-GCM using the STOW1 envelope.
     */
    fun encryptBytes(plaintext: ByteArray, passphrase: CharArray): ByteArray {
        val salt = ByteArray(SALT_LEN).also { random.nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { random.nextBytes(it) }
        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext)

        val baos = ByteArrayOutputStream(MAGIC.size + SALT_LEN + IV_LEN + ciphertext.size)
        baos.write(MAGIC)
        baos.write(salt)
        baos.write(iv)
        baos.write(ciphertext)
        return baos.toByteArray()
    }

    /**
     * Decrypts a STOW1 AES-256-GCM stream and returns (plaintextBytes, plaintextSha256).
     * Throws AEADBadTagException / IOException on wrong passphrase or tampered ciphertext.
     */
    fun decryptStreamAndHash(
        input: InputStream,
        output: OutputStream,
        passphrase: CharArray,
        onBytesProcessed: ((Long) -> Unit)? = null
    ): Pair<Long, String> {
        val dis = DataInputStream(input)
        val header = ByteArray(MAGIC.size)
        dis.readFully(header)
        require(header.contentEquals(MAGIC)) { tr(R.string.err_bad_vault) }

        val salt = ByteArray(SALT_LEN)
        val iv = ByteArray(IV_LEN)
        dis.readFully(salt)
        dis.readFully(iv)

        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))

        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_SIZE)
        var total = 0L

        CipherInputStream(dis, cipher).use { cis ->
            var read: Int
            while (cis.read(buffer).also { read = it } != -1) {
                digest.update(buffer, 0, read)
                output.write(buffer, 0, read)
                total += read
                onBytesProcessed?.invoke(read.toLong())
            }
        }
        output.flush()
        return total to digest.digest().toHexString()
    }

    /**
     * Wraps a destination [OutputStream] in a streaming STOW1 AES-256-GCM encrypting stream
     * so compressed archives can stream directly to USB-C/microSD/SMB/SFTP/HTTP with zero
     * temporary files on the phone. Closing the returned stream finalizes the GCM auth tag.
     */
    fun wrapEncryptingOutputStream(output: OutputStream, passphrase: CharArray): OutputStream {
        val salt = ByteArray(SALT_LEN).also { random.nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { random.nextBytes(it) }
        val key = deriveKey(passphrase, salt)

        val dos = DataOutputStream(output)
        dos.write(MAGIC)
        dos.write(salt)
        dos.write(iv)
        dos.flush()

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        return CipherOutputStream(output, cipher)
    }

    /**
     * Wraps an encrypted STOW1 AES-256-GCM [InputStream] in a streaming decrypting stream
     * so compressed encrypted archives can be read/verified/restored with zero temp staging.
     */
    fun wrapDecryptingInputStream(input: InputStream, passphrase: CharArray): InputStream {
        val dis = DataInputStream(input)
        val header = ByteArray(MAGIC.size)
        dis.readFully(header)
        require(header.contentEquals(MAGIC)) { tr(R.string.err_bad_vault) }

        val salt = ByteArray(SALT_LEN)
        val iv = ByteArray(IV_LEN)
        dis.readFully(salt)
        dis.readFully(iv)

        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        return CipherInputStream(dis, cipher)
    }

    fun decryptBytes(encrypted: ByteArray, passphrase: CharArray): ByteArray {
        val out = ByteArrayOutputStream()
        decryptStreamAndHash(encrypted.inputStream(), out, passphrase)
        return out.toByteArray()
    }

    private fun deriveKey(passphrase: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase, salt, PBKDF2_ITERATIONS, KEY_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val keyBytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(keyBytes, "AES")
    }

    private fun ByteArray.toHexString(): String =
        joinToString("") { "%02x".format(it) }
}

