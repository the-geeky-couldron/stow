package dev.stow.backup.engine

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.Telephony
import android.telephony.TelephonyManager
import dev.stow.backup.R
import dev.stow.backup.util.reason
import dev.stow.backup.util.tr
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MessageImportState(
    val isRunning: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val result: MessageImportResult? = null
)

data class MessageImportResult(val added: Int, val alreadyThere: Int, val failed: Int, val stopped: String? = null)

/** Puts backed-up SMS and MMS into Android's message store. Only works while Stow is the messaging app. */
class MessageImporter(
    private val context: Context,
    private val exporter: StructuredDataExporter,
    private val isMessagingApp: () -> Boolean = { MessagingRole.isHeld(context) }
) {
    // Outlives the screen: leaving it must not stop half way.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cancelled = AtomicBoolean(false)

    private val _state = MutableStateFlow(MessageImportState())
    val state: StateFlow<MessageImportState> = _state.asStateFlow()

    /** Folders with messages that an earlier restore left on this phone. */
    fun restoredFolders(): List<File> =
        File(Environment.getExternalStorageDirectory(), "Documents/StowRestored").listFiles().orEmpty()
            .map { File(it, "Messages") }
            .filter(MessageFormats::hasStowMessages)
            .sortedByDescending { it.lastModified() }

    fun cancel() = cancelled.set(true)

    fun start(files: List<Uri>) {
        if (_state.value.isRunning) return
        cancelled.set(false)
        _state.value = MessageImportState(isRunning = true)
        scope.launch {
            val result = runCatching { run(restoredFolders(), files) }
                .getOrElse { MessageImportResult(0, 0, 0, it.reason) }
            _state.value = MessageImportState(result = result)
        }
    }

    internal fun run(folders: List<File>, files: List<Uri>): MessageImportResult {
        val sources = folders.map { folder -> { _: Boolean, sink: MessageSink -> MessageFormats.readStowFolder(folder, sink) } } +
            files.map { uri ->
                { withAttachments: Boolean, sink: MessageSink ->
                    try {
                        withFile(uri) { MessageFormats.readForeign(it, withAttachments, sink) }
                    } catch (e: MessageImportStopped) {
                        throw e
                    } catch (_: Exception) {
                        sink.unreadable()
                    }
                }
            }

        var added = 0
        var alreadyThere = 0
        var failed = 0
        var stopped: String? = null
        try {
            // First pass: how much there is, and which numbers belong to this phone's owner. Those
            // must not become part of a conversation.
            var total = 0
            val own = mutableSetOf<String>()
            ownNumber()?.let { own += numberKey(it) }
            for (read in sources) read(false, object : MessageSink {
                override fun message(message: PhoneMessage) {
                    if (cancelled.get()) throw MessageImportStopped(roleLost = false)
                    total++
                    val to = message.mms?.to ?: return
                    if (message.box == RECEIVED && to.size == 1) own += numberKey(to[0])
                }
                override fun unreadable() = Unit
            })

            val onPhone = existingMessages()
            var done = 0
            for (read in sources) {
                // Counted rather than just noted, so two equal messages in one backup both come back.
                val left = HashMap(onPhone)
                read(true, object : MessageSink {
                    override fun message(message: PhoneMessage) {
                        if (cancelled.get()) throw MessageImportStopped(roleLost = false)
                        val key = keyOf(message)
                        val same = left[key] ?: 0
                        if (same > 0) {
                            left[key] = same - 1
                            alreadyThere++
                        } else {
                            // Without the role Android drops new messages without an error.
                            if (!isMessagingApp()) throw MessageImportStopped(roleLost = true)
                            if (runCatching { add(message, own) }.getOrDefault(false)) {
                                added++
                                onPhone[key] = (onPhone[key] ?: 0) + 1
                                failed += message.mms?.missingAttachments ?: 0
                            } else {
                                failed++
                            }
                        }
                        done++
                        if (done % 25 == 0) _state.update { it.copy(done = done, total = total) }
                    }
                    override fun unreadable() { failed++ }
                })
            }
        } catch (e: MessageImportStopped) {
            stopped = tr(if (e.roleLost) R.string.msg_role_lost else R.string.err_cancelled)
        }
        return MessageImportResult(added, alreadyThere, failed, stopped)
    }

    // ---- Files from other apps ----

    suspend fun kindOf(uri: Uri): ForeignBackup = withContext(Dispatchers.IO) {
        runCatching { withFile(uri, MessageFormats::kindOf) }.getOrDefault(ForeignBackup.UNKNOWN)
    }

    /** Calls don't need Stow to be the messaging app. */
    suspend fun importCalls(uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        val calls = mutableListOf<CallLogExportRecord>()
        var bad = 0
        withFile(uri) { file ->
            MessageFormats.readForeign(file, false, object : MessageSink {
                override fun message(message: PhoneMessage) = Unit
                override fun call(call: CallLogExportRecord) { calls += call }
                override fun unreadable() { bad++ }
            })
        }
        val result = exporter.importCallLogs(calls)
        result.copy(failed = result.failed + bad)
    }

    /** Opens a picked document as a file: directly where Android allows it, otherwise through a temporary copy. */
    private fun <T> withFile(uri: Uri, use: (File) -> T): T {
        val fd: ParcelFileDescriptor? = context.contentResolver.openFileDescriptor(uri, "r")
        fd?.use {
            val direct = File("/proc/self/fd/${it.fd}")
            if (runCatching { direct.inputStream().use { input -> input.read() } >= 0 && direct.length() > 0 }.getOrDefault(false)) {
                return use(direct)
            }
        }
        val copy = File.createTempFile("messages", null, context.cacheDir)
        try {
            (context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())).use { input ->
                copy.outputStream().use { input.copyTo(it) }
            }
            return use(copy)
        } finally {
            copy.delete()
        }
    }

    // ---- Android's message store ----

    @Suppress("DEPRECATION", "MissingPermission")
    private fun ownNumber(): String? = runCatching {
        context.getSystemService(TelephonyManager::class.java)?.line1Number?.takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun existingMessages(): MutableMap<String, Int> {
        val resolver = context.contentResolver
        val found = HashMap<String, Int>()
        fun count(key: String) { found[key] = (found[key] ?: 0) + 1 }
        resolver.query(Telephony.Sms.CONTENT_URI, arrayOf("date", "type", "address", "body"), null, null, null)?.use { c ->
            while (c.moveToNext()) count(smsKey(c.getLong(0), c.getInt(1), c.getString(2).orEmpty(), c.getString(3).orEmpty()))
        } ?: error("SMS could not be read")

        val texts = HashMap<Long, MutableList<String>>()
        val attachments = HashMap<Long, Int>()
        resolver.query(PARTS, arrayOf("mid", "ct", "text"), null, null, null)?.use { c ->
            while (c.moveToNext()) when (c.getString(1).orEmpty().lowercase()) {
                "application/smil" -> Unit
                "text/plain" -> texts.getOrPut(c.getLong(0)) { mutableListOf() } += c.getString(2).orEmpty()
                else -> attachments[c.getLong(0)] = (attachments[c.getLong(0)] ?: 0) + 1
            }
        } ?: error("MMS could not be read")
        resolver.query(Telephony.Mms.CONTENT_URI, arrayOf("_id", "date", "msg_box"), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                count(mmsKey(c.getLong(1), c.getInt(2), texts[id].orEmpty().joinToString("\n"), attachments[id] ?: 0))
            }
        } ?: error("MMS could not be read")
        return found
    }

    private fun keyOf(m: PhoneMessage): String =
        if (m.mms == null) smsKey(m.dateMs, m.box, m.address, m.text)
        else mmsKey(m.dateMs / 1000, m.box, m.text, m.mms.attachments.size)

    private fun smsKey(dateMs: Long, box: Int, address: String, body: String) =
        "S|$dateMs|${box == RECEIVED}|${numberKey(address)}|$body"

    private fun mmsKey(dateSec: Long, box: Int, text: String, attachments: Int) =
        "M|$dateSec|${box == RECEIVED}|$attachments|$text"

    private fun add(m: PhoneMessage, own: Set<String>): Boolean = if (m.mms == null) addSms(m) else addMms(m, m.mms, own)

    private fun addSms(m: PhoneMessage): Boolean {
        val values = ContentValues().apply {
            put(Telephony.Sms.ADDRESS, m.address)
            put(Telephony.Sms.BODY, m.text)
            put(Telephony.Sms.DATE, m.dateMs)
            put(Telephony.Sms.TYPE, safeBox(m.box))
            put(Telephony.Sms.READ, if (m.read) 1 else 0)
            put(Telephony.Sms.SEEN, 1)
        }
        return insert(Telephony.Sms.CONTENT_URI, values) != null
    }

    private fun addMms(m: PhoneMessage, mms: MmsContent, own: Set<String>): Boolean {
        val received = m.box == RECEIVED
        val everyone = (if (received) listOf(mms.from) + mms.to else mms.to).filter { it.isNotBlank() }.distinct()
        val others = everyone.filter { numberKey(it) !in own }.ifEmpty { everyone.take(1) }
        if (others.isEmpty()) return false
        val message = insert(
            Telephony.Mms.CONTENT_URI,
            ContentValues().apply {
                put(Telephony.Mms.THREAD_ID, Telephony.Threads.getOrCreateThreadId(context, others.toSet()))
                put(Telephony.Mms.DATE, m.dateMs / 1000)
                put(Telephony.Mms.MESSAGE_BOX, safeBox(m.box))
                put(Telephony.Mms.READ, if (m.read) 1 else 0)
                put(Telephony.Mms.SEEN, 1)
                put(Telephony.Mms.MESSAGE_TYPE, if (received) RETRIEVED else SEND_REQUEST)
                put(Telephony.Mms.MMS_VERSION, 0x12)
                put(Telephony.Mms.MESSAGE_CLASS, "personal")
                put(Telephony.Mms.CONTENT_TYPE, "application/vnd.wap.multipart.related")
                if (mms.subject.isNotEmpty()) {
                    put(Telephony.Mms.SUBJECT, storedSubject(mms.subject))
                    put(Telephony.Mms.SUBJECT_CHARSET, UTF_8_MIB)
                }
            }
        ) ?: return false
        val id = ContentUris.parseId(message)
        try {
            val people = listOf(MessageFormats.FROM to (if (received) mms.from else MessageFormats.SELF)) +
                mms.to.map { MessageFormats.TO to it }
            for ((type, address) in people) {
                if (address.isBlank()) continue
                val values = ContentValues().apply {
                    put(Telephony.Mms.Addr.ADDRESS, address)
                    put(Telephony.Mms.Addr.TYPE, type)
                    put(Telephony.Mms.Addr.CHARSET, UTF_8_MIB)
                }
                checkNotNull(context.contentResolver.insert(Uri.parse("content://mms/$id/addr"), values))
            }
            val parts = Uri.parse("content://mms/$id/part")
            if (m.text.isNotEmpty()) {
                val values = ContentValues().apply {
                    put(Telephony.Mms.Part.CONTENT_TYPE, "text/plain")
                    put(Telephony.Mms.Part.CHARSET, UTF_8_MIB)
                    put(Telephony.Mms.Part.CONTENT_ID, "<text>")
                    put(Telephony.Mms.Part.CONTENT_LOCATION, "text.txt")
                    put(Telephony.Mms.Part.TEXT, m.text)
                }
                checkNotNull(context.contentResolver.insert(parts, values))
            }
            mms.attachments.forEachIndexed { i, attachment ->
                val name = attachment.name.ifBlank { "attachment$i" }
                val values = ContentValues().apply {
                    put(Telephony.Mms.Part.CONTENT_TYPE, attachment.type)
                    put(Telephony.Mms.Part.CONTENT_ID, "<$i>")
                    put(Telephony.Mms.Part.CONTENT_LOCATION, name)
                    put(Telephony.Mms.Part.NAME, name)
                }
                val part = checkNotNull(context.contentResolver.insert(parts, values))
                checkNotNull(context.contentResolver.openOutputStream(part)).use { out ->
                    attachment.open().use { it.copyTo(out) }
                }
            }
            return true
        } catch (_: Exception) {
            // Half a message is worse than none: it would look complete and block a second try.
            runCatching { context.contentResolver.delete(message, null, null) }
            return false
        }
    }

    /** Android answers with id 0 when it quietly ignored the message. */
    private fun insert(uri: Uri, values: ContentValues): Uri? =
        context.contentResolver.insert(uri, values)?.takeIf { (it.lastPathSegment?.toLongOrNull() ?: 0L) > 0L }

    companion object {
        private const val RECEIVED = 1
        private const val FAILED = 5
        private const val RETRIEVED = 132
        private const val SEND_REQUEST = 128
        private const val UTF_8_MIB = 106
        private val PARTS: Uri by lazy { Uri.parse("content://mms/part") }

        /** Messages that were still waiting to be sent come back as "not sent", so nothing goes out now. */
        fun safeBox(box: Int): Int = if (box in 1..3) box else FAILED

        /** The same for "+49 170 1234567" and "0170 1234567"; names and short codes are kept as they are. */
        fun numberKey(address: String): String {
            val digits = address.filter { it.isDigit() }
            val isNumber = digits.length >= 7 && address.none { it.isLetter() || it == ';' || it == ',' }
            return if (isNumber) digits.takeLast(8) else address.trim().lowercase()
        }

        fun storedSubject(subject: String): String = String(subject.toByteArray(), Charsets.ISO_8859_1)
    }
}
