package dev.stow.backup.engine

import java.io.ByteArrayOutputStream

/**
 * The short notice a network sends when an MMS is waiting to be downloaded. Stow only files it, so the
 * real messaging app can fetch the message later. Layout: OMA MMS Encapsulation, message type 130.
 */
data class MmsNotice(
    val location: String,
    val transactionId: String,
    val from: String,
    val subject: String,
    val messageClass: String,
    val sizeBytes: Long,
    val version: Int,
    /** Seconds; counted from now when [expiryIsRelative]. */
    val expiry: Long,
    val expiryIsRelative: Boolean
) {
    companion object {
        /** Returns null for anything that isn't a complete notice. */
        fun parse(data: ByteArray): MmsNotice? = runCatching { Reader(data).read() }.getOrNull()
    }

    private class Reader(private val data: ByteArray) {
        private var at = 0

        private fun peek() = data[at].toInt() and 0xFF
        private fun next() = peek().also { at++ }

        fun read(): MmsNotice? {
            var type = 0
            var location = ""
            var transaction = ""
            var from = ""
            var subject = ""
            var messageClass = "personal"
            var size = 0L
            var version = 0x12
            var expiry = 0L
            var relative = true
            while (at < data.size) {
                when (next()) {
                    0x8C -> type = next()
                    0x98 -> transaction = text()
                    0x8D -> version = next() and 0x7F
                    0x83 -> location = text()
                    0x8E -> size = number()
                    0x96 -> subject = encodedText()
                    0x8A -> messageClass = if (peek() >= 0x80) CLASSES.getOrElse(next() - 0x80) { "personal" } else text()
                    0x89 -> block { if (next() == 0x80) from = encodedText().substringBefore("/TYPE=") }
                    0x88 -> block {
                        relative = next() == 0x81
                        expiry = number()
                    }
                    else -> skip()
                }
            }
            if (type != NOTIFICATION || location.isEmpty()) return null
            return MmsNotice(location, transaction, from, subject, messageClass, size, version, expiry, relative)
        }

        /** Reads a value that starts with its own length, and always ends up right after it. */
        private fun block(read: () -> Unit) {
            val length = length()
            val end = at + length
            require(end <= data.size)
            read()
            at = end
        }

        private fun length(): Int {
            val first = next()
            require(first <= 31)
            if (first < 31) return first
            var value = 0
            do {
                val b = next()
                value = (value shl 7) or (b and 0x7F)
                require(value in 0..data.size)
            } while (b and 0x80 != 0)
            return value
        }

        private fun number(): Long {
            var value = 0L
            repeat(next()) { value = (value shl 8) or next().toLong() }
            return value
        }

        private fun text(): String {
            if (peek() == 0x7F || peek() == '"'.code) at++
            val out = ByteArrayOutputStream()
            while (true) {
                val b = next()
                if (b == 0) return out.toByteArray().decodeToString()
                out.write(b)
            }
        }

        private fun encodedText(): String {
            if (peek() > 31) return text()
            var value = ""
            block {
                if (peek() >= 0x80) next() else number() // The character set; in practice always UTF-8 or ASCII.
                value = text()
            }
            return value
        }

        private fun skip() {
            when {
                peek() >= 0x80 -> at++
                peek() <= 31 -> block {}
                else -> text()
            }
        }
    }
}

private const val NOTIFICATION = 0x82
private val CLASSES = listOf("personal", "advertisement", "informational", "auto")
