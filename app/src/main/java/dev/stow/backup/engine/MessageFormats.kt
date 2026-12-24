package dev.stow.backup.engine

import android.util.Xml
import android.webkit.MimeTypeMap
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.Base64
import java.util.zip.ZipFile
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeToSequence
import org.xmlpull.v1.XmlPullParser

/** One SMS, or one MMS when [mms] is set. [box] uses Android's numbers: 1 received, 2 sent, 3 draft. */
class PhoneMessage(
    val dateMs: Long,
    val box: Int,
    val read: Boolean,
    val address: String,
    val text: String,
    val mms: MmsContent? = null
)

class MmsContent(
    val subject: String,
    val from: String,
    val to: List<String>,
    val attachments: List<MmsAttachment>,
    /** Attachments the backup mentions but does not contain. */
    val missingAttachments: Int = 0
)

class MmsAttachment(val type: String, val name: String, val open: () -> InputStream)

/** What a backup made by another app holds. */
enum class ForeignBackup { MESSAGES, CALLS, UNKNOWN }

/** Receives what a reader finds. */
interface MessageSink {
    fun message(message: PhoneMessage)
    fun call(call: CallLogExportRecord) = Unit
    fun unreadable()
}

/**
 * Reads messages from Stow's own restored files and from backups made by "SMS Backup & Restore" (XML)
 * and "SMS Import / Export" (ZIP or JSON). Written from the published formats, not from those apps' code.
 */
@OptIn(ExperimentalSerializationApi::class)
object MessageFormats {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Address kinds in Android's message store. */
    const val FROM = 137
    const val TO = 151
    private const val CC = 130
    private const val BCC = 129

    // ---- Stow ----

    fun hasStowMessages(folder: File): Boolean =
        File(folder, "sms_messages.json").isFile || File(folder, "mms_messages.json").isFile

    /** Reads a restored "Messages" folder. */
    fun readStowFolder(folder: File, sink: MessageSink) {
        File(folder, "sms_messages.json").takeIf { it.isFile }?.let { file ->
            guarded(sink) {
                file.inputStream().buffered().use { input ->
                    json.decodeToSequence<SmsExportRecord>(input).forEach {
                        sink.message(PhoneMessage(it.dateMs, it.type, it.read != 0, it.address, it.body))
                    }
                }
            }
        }
        File(folder, "mms_messages.json").takeIf { it.isFile }?.let { file ->
            val root = folder.canonicalFile
            guarded(sink) {
                file.inputStream().buffered().use { input ->
                    for (it in json.decodeToSequence<MmsExportRecord>(input)) {
                        // Only a notice that a message was waiting; the message itself was never on the phone.
                        if (it.notDownloaded) continue
                        val found = it.attachments.mapIndexedNotNull { i, path ->
                            val attachment = File(root, path).canonicalFile
                            if (!attachment.startsWith(root) || !attachment.isFile) return@mapIndexedNotNull null
                            val type = it.attachmentTypes.getOrNull(i) ?: typeOf(attachment.extension)
                            MmsAttachment(type, attachment.name.substringAfter('-')) { attachment.inputStream() }
                        }
                        sink.message(
                            PhoneMessage(
                                it.dateMs, it.type, it.read != 0, it.from, it.text,
                                MmsContent(it.subject, it.from, it.to, found, it.attachments.size - found.size)
                            )
                        )
                    }
                }
            }
        }
    }

    private fun typeOf(extension: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension.lowercase()) ?: "application/octet-stream"

    // ---- Other apps ----

    /** Looks at the start of a file only. */
    fun kindOf(file: File): ForeignBackup {
        val head = file.inputStream().use { input ->
            val bytes = ByteArray(4096)
            var size = 0
            while (size < bytes.size) {
                val n = input.read(bytes, size, bytes.size - size)
                if (n < 0) break
                size += n
            }
            bytes.copyOf(size)
        }
        if (head.size > 3 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()) {
            val hasMessages = runCatching { ZipFile(file).use { it.getEntry(NDJSON) != null } }.getOrDefault(false)
            return if (hasMessages) ForeignBackup.MESSAGES else ForeignBackup.UNKNOWN
        }
        val text = head.decodeToString().trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        return when {
            text.startsWith("<") -> when {
                Regex("<calls[\\s>]").containsMatchIn(text) -> ForeignBackup.CALLS
                Regex("<smses[\\s>]").containsMatchIn(text) -> ForeignBackup.MESSAGES
                else -> ForeignBackup.UNKNOWN
            }
            text.startsWith("[") || text.startsWith("{") -> when {
                "\"duration\"" in text || "\"durationSec\"" in text -> ForeignBackup.CALLS
                "\"address\"" in text || "\"m_type\"" in text -> ForeignBackup.MESSAGES
                else -> ForeignBackup.UNKNOWN
            }
            else -> ForeignBackup.UNKNOWN
        }
    }

    /** Reads any supported backup. Without [withAttachments], attachments are listed but come out empty. */
    fun readForeign(file: File, withAttachments: Boolean, sink: MessageSink) = guarded(sink) {
        val first = file.inputStream().use { input -> generateSequence { input.read().takeIf { it >= 0 } }.firstOrNull { it.toChar() in "P<[{" } }
        when (first?.toChar()) {
            'P' -> ZipFile(file).use { zip ->
                val entry = zip.getEntry(NDJSON) ?: throw FileNotFoundException(NDJSON)
                zip.getInputStream(entry).buffered().use { readJson(it, zip, sink) }
            }
            '<' -> file.inputStream().buffered().use { readXml(it, withAttachments, sink) }
            else -> file.inputStream().buffered().use { readJson(it, null, sink) }
        }
    }

    /** A damaged file still gives up everything before the damage. */
    private inline fun guarded(sink: MessageSink, read: () -> Unit) {
        try {
            read()
        } catch (e: MessageImportStopped) {
            throw e
        } catch (_: Exception) {
            sink.unreadable()
        }
    }

    // ---- SMS Backup & Restore ----

    internal fun readXml(input: InputStream, withAttachments: Boolean, sink: MessageSink) {
        val xml = Xml.newPullParser()
        xml.setInput(input, null)
        fun attr(name: String): String? = xml.getAttributeValue(null, name)?.takeIf { it != "null" }

        var complete = false
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType == XmlPullParser.END_TAG && xml.depth == 1) complete = true
            if (xml.eventType != XmlPullParser.START_TAG) continue
            when (xml.name) {
                "sms" -> {
                    val date = attr("date")?.toLongOrNull()
                    if (date == null) sink.unreadable() else sink.message(
                        PhoneMessage(
                            date, attr("type")?.toIntOrNull() ?: 1, attr("read") != "0",
                            attr("address").orEmpty(), xml.getAttributeValue(null, "body").orEmpty()
                        )
                    )
                }
                "mms" -> {
                    val date = attr("date")?.toLongOrNull()
                    val box = attr("msg_box")?.toIntOrNull() ?: 1
                    val read = attr("read") != "0"
                    val subject = subject(attr("sub"))
                    val waiting = attr("m_type") == "130"
                    val address = attr("address").orEmpty()
                    val texts = mutableListOf<String>()
                    val attachments = mutableListOf<MmsAttachment>()
                    val people = mutableListOf<Pair<Int, String>>()
                    val depth = xml.depth
                    while (!(xml.next() == XmlPullParser.END_TAG && xml.depth == depth)) {
                        if (xml.eventType == XmlPullParser.END_DOCUMENT) error("cut off")
                        if (xml.eventType != XmlPullParser.START_TAG) continue
                        if (xml.name == "addr") people += (attr("type")?.toIntOrNull() ?: TO) to attr("address").orEmpty()
                        if (xml.name != "part") continue
                        val type = attr("ct").orEmpty().lowercase()
                        when (type) {
                            "application/smil" -> Unit
                            "text/plain" -> attr("text")?.let { texts += it }
                            else -> {
                                val name = attr("cl") ?: attr("name") ?: attr("fn") ?: ""
                                val data = if (withAttachments) Base64.getMimeDecoder().decode(attr("data").orEmpty()) else ByteArray(0)
                                attachments += MmsAttachment(type, name) { ByteArrayInputStream(data) }
                            }
                        }
                    }
                    if (waiting) continue
                    if (date == null) sink.unreadable()
                    else sink.message(mms(date, box, read, subject, texts, attachments, 0, people, address))
                }
                "call" -> {
                    val date = attr("date")?.toLongOrNull()
                    if (date == null) sink.unreadable() else sink.call(
                        CallLogExportRecord(
                            number = attr("number").orEmpty(),
                            cachedName = attr("contact_name")?.takeIf { it != "(Unknown)" },
                            dateMs = date,
                            durationSec = attr("duration")?.toLongOrNull() ?: 0L,
                            type = attr("type")?.toIntOrNull() ?: 1
                        )
                    )
                }
            }
        }
        // The parser doesn't complain about a file that was cut off between two messages.
        if (!complete) sink.unreadable()
    }

    // ---- SMS Import / Export, and Stow's own JSON ----

    internal fun readJson(input: InputStream, zip: ZipFile?, sink: MessageSink) {
        for (item in json.decodeToSequence<JsonObject>(input)) {
            val dateMs = item.text("dateMs")?.toLongOrNull()
            val date = dateMs ?: item.text("date")?.toLongOrNull()
            when {
                date == null -> sink.unreadable()
                item.text("duration") != null || item.text("durationSec") != null -> sink.call(
                    CallLogExportRecord(
                        number = item.text("number").orEmpty(),
                        cachedName = item.text("cachedName") ?: item.text("name"),
                        dateMs = date,
                        durationSec = (item.text("durationSec") ?: item.text("duration"))?.toLongOrNull() ?: 0L,
                        type = item.text("type")?.toIntOrNull() ?: 1
                    )
                )
                item["__parts"] != null || item.text("m_type") != null -> {
                    if (item.text("m_type") == "130") continue
                    val texts = mutableListOf<String>()
                    val attachments = mutableListOf<MmsAttachment>()
                    var missing = 0
                    for (part in item["__parts"].objects()) {
                        val type = part.text("ct").orEmpty().lowercase()
                        if (type == "application/smil") continue
                        if (type == "text/plain" && part.text("text") != null) {
                            texts += part.text("text")!!
                            continue
                        }
                        val stored = (part.text("_data") ?: part.text("_DATA"))?.substringAfterLast('/')
                        val entry = stored?.let { zip?.getEntry("data/$it") }
                        if (zip == null || entry == null) missing++
                        else attachments += MmsAttachment(type, part.text("name") ?: part.text("cl") ?: "") {
                            BufferedInputStream(zip.getInputStream(entry))
                        }
                    }
                    val people = item["__sender_address"].objects().map { FROM to it.text("address").orEmpty() } +
                        item["__recipient_addresses"].objects().map { TO to it.text("address").orEmpty() }
                    // Unlike SMS, Android counts MMS dates in seconds.
                    sink.message(
                        mms(
                            date * 1000, item.text("msg_box")?.toIntOrNull() ?: 1, item.text("read") != "0",
                            subject(item.text("sub")), texts, attachments, missing, people, ""
                        )
                    )
                }
                else -> sink.message(
                    PhoneMessage(
                        date, item.text("type")?.toIntOrNull() ?: 1, item.text("read") != "0",
                        item.text("address").orEmpty(), item.text("body").orEmpty()
                    )
                )
            }
        }
    }

    private fun JsonObject.text(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private fun JsonElement?.objects(): List<JsonObject> = when (this) {
        is JsonObject -> listOf(this)
        is JsonArray -> filterIsInstance<JsonObject>()
        else -> emptyList()
    }

    private fun mms(
        dateMs: Long, box: Int, read: Boolean, subject: String, texts: List<String>,
        attachments: List<MmsAttachment>, missing: Int, people: List<Pair<Int, String>>, fallback: String
    ): PhoneMessage {
        val known = people.filter { (_, address) -> address.isNotBlank() && address != SELF }
        var from = known.firstOrNull { it.first == FROM }?.second.orEmpty()
        var to = known.filter { it.first == TO || it.first == CC || it.first == BCC }.map { it.second }.distinct()
        // Some files only name the other people in the conversation, joined by "~".
        if (known.isEmpty()) {
            val others = fallback.split('~').filter { it.isNotBlank() }
            if (box == 1) from = others.firstOrNull().orEmpty() else to = others
        }
        return PhoneMessage(
            dateMs, box, read, from, texts.joinToString("\n"), MmsContent(subject, from, to, attachments, missing)
        )
    }

    /** Android stores UTF-8 subjects as if every byte were a letter, and other apps copy that as it is. */
    internal fun subject(stored: String?): String {
        if (stored == null || stored.any { it.code > 0xFF } || stored.none { it.code > 0x7F }) return stored.orEmpty()
        return runCatching {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(stored.toByteArray(Charsets.ISO_8859_1))).toString()
        }.getOrDefault(stored)
    }

    /** Android's own placeholder for "this phone". */
    const val SELF = "insert-address-token"
    private const val NDJSON = "messages.ndjson"
}

/** Thrown to leave a reader early. */
class MessageImportStopped(val roleLost: Boolean) : Exception()
