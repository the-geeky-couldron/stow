package dev.stow.backup.engine

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.CalendarContract
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Nickname
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.CommonDataKinds.Website
import android.provider.Telephony
import dev.stow.backup.data.model.BackupCategory
import java.io.File
import java.io.FileNotFoundException
import java.io.OutputStream
import java.util.TimeZone
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class SmsExportRecord(
    val address: String,
    val body: String,
    val dateMs: Long,
    val type: Int,
    val read: Int,
    val threadId: Long
)

@Serializable
data class MmsExportRecord(
    val id: Long,
    val threadId: Long,
    val dateMs: Long,
    val type: Int,
    val read: Int,
    val subject: String,
    val text: String,
    val from: String,
    val to: List<String>,
    /** Files beside this one, such as "MMS/12-photo.jpg". */
    val attachments: List<String>,
    /** The kind of each attachment, such as "image/jpeg". Empty in backups made by 1.2.1. */
    val attachmentTypes: List<String> = emptyList(),
    val notDownloaded: Boolean = false
)

/** How many entries were added to the phone, and how many Android refused. */
data class ImportResult(val imported: Int, val failed: Int)

@Serializable
data class CallLogExportRecord(
    val number: String,
    val cachedName: String?,
    val dateMs: Long,
    val durationSec: Long,
    val type: Int
)

@Serializable
data class InstalledAppInventoryRecord(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val versionCode: Long,
    val apkSizeBytes: Long
)

class StructuredDataExporter(private val context: Context) {

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    fun exportContactsVcf(outputFile: File): Int {
        class Found(val name: String) {
            var card = ContactCard(name)
            var displayPhotoId = 0L
            var photoRowId = 0L
        }

        val resolver = context.contentResolver
        val contacts = LinkedHashMap<Long, Found>()
        resolver.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
            null,
            null,
            "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} ASC"
        )?.use { c ->
            while (c.moveToNext()) {
                contacts[c.getLong(0)] = Found(c.getString(1).orEmpty().ifBlank { "Unnamed Contact" })
            }
        } ?: error("Contacts could not be read")

        val columns = arrayOf(ContactsContract.Data._ID, ContactsContract.Data.CONTACT_ID, ContactsContract.Data.MIMETYPE) +
            (1..14).map { "data$it" }
        resolver.query(ContactsContract.Data.CONTENT_URI, columns, null, null, ContactsContract.Data.CONTACT_ID)?.use { c ->
            while (c.moveToNext()) {
                val found = contacts[c.getLong(1)] ?: continue
                val card = found.card
                val mime = c.getString(2)
                // Column "dataN" of the row. Its meaning depends on the kind of data.
                fun data(n: Int): String = if (mime == Photo.CONTENT_ITEM_TYPE) "" else c.getString(n + 2)?.trim().orEmpty()
                fun <T> typed(value: T, types: Map<Int, String>) =
                    Labelled(value, types[data(2).toIntOrNull()].orEmpty(), if (data(2) == "0") data(3) else "")
                found.card = when (mime) {
                    StructuredName.CONTENT_ITEM_TYPE -> if (!card.name.isBlank()) card else card.copy(
                        name = PersonName(data(3), data(2), data(5), data(4), data(6)),
                        phonetic = PersonName(data(9), data(7), data(8))
                    )
                    Nickname.CONTENT_ITEM_TYPE -> card.copy(nicknames = card.nicknames.with(data(1)))
                    Phone.CONTENT_ITEM_TYPE -> card.copy(phones = card.phones.with(typed(data(1), PHONE_TYPES)))
                    Email.CONTENT_ITEM_TYPE -> card.copy(emails = card.emails.with(typed(data(1), EMAIL_TYPES)))
                    StructuredPostal.CONTENT_ITEM_TYPE -> {
                        val parts = PostalAddress(data(5), data(6), data(4), data(7), data(8), data(9), data(10))
                        val address = if (parts == PostalAddress()) PostalAddress(street = data(1)) else parts
                        if (address == PostalAddress()) card
                        else card.copy(addresses = (card.addresses + typed(address, POSTAL_TYPES)).distinct())
                    }
                    Organization.CONTENT_ITEM_TYPE -> card.copy(
                        company = card.company.ifBlank { data(1) },
                        jobTitle = card.jobTitle.ifBlank { data(4) },
                        department = card.department.ifBlank { data(5) }
                    )
                    Website.CONTENT_ITEM_TYPE -> card.copy(websites = card.websites.with(data(1)))
                    Note.CONTENT_ITEM_TYPE -> card.copy(notes = card.notes.with(data(1)))
                    Event.CONTENT_ITEM_TYPE -> {
                        val kind = when (data(2).toIntOrNull()) {
                            Event.TYPE_BIRTHDAY -> "BIRTHDAY"
                            Event.TYPE_ANNIVERSARY -> "ANNIVERSARY"
                            else -> "OTHER"
                        }
                        card.copy(dates = card.dates.with(Labelled(data(1), kind, if (data(2) == "0") data(3) else "")))
                    }
                    Photo.CONTENT_ITEM_TYPE -> {
                        if (found.photoRowId == 0L) {
                            found.photoRowId = c.getLong(0)
                            found.displayPhotoId = c.getLong(c.getColumnIndexOrThrow(Photo.PHOTO_FILE_ID))
                        }
                        card
                    }
                    else -> card
                }
            }
        } ?: error("Contacts could not be read")

        outputFile.parentFile?.mkdirs()
        outputFile.bufferedWriter(Charsets.UTF_8).use { out ->
            // Photos are read one at a time, so thousands of them don't fill the memory.
            for (found in contacts.values) {
                VCard.write(found.card.copy(photo = readContactPhoto(found.displayPhotoId, found.photoRowId)), out)
            }
        }
        return contacts.size
    }

    private fun List<String>.with(value: String) = if (value.isBlank() || value in this) this else this + value

    @JvmName("withLabelled")
    private fun List<Labelled<String>>.with(item: Labelled<String>) =
        if (item.value.isBlank() || any { it.value == item.value && it.type == item.type }) this else this + item

    /** The full photo, or the small preview when that is all the phone has. */
    private fun readContactPhoto(displayPhotoId: Long, photoRowId: Long): ByteArray? {
        val resolver = context.contentResolver
        if (displayPhotoId > 0) {
            runCatching {
                val uri = ContentUris.withAppendedId(ContactsContract.DisplayPhoto.CONTENT_URI, displayPhotoId)
                resolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        if (photoRowId <= 0) return null
        return runCatching {
            resolver.query(
                ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, photoRowId),
                arrayOf(Photo.PHOTO), null, null, null
            )?.use { c -> if (c.moveToFirst()) c.getBlob(0) else null }
        }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    fun exportSms(jsonFile: File, xmlFile: File): Int {
        val records = mutableListOf<SmsExportRecord>()
        context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            arrayOf(
                Telephony.Sms.ADDRESS,
                Telephony.Sms.BODY,
                Telephony.Sms.DATE,
                Telephony.Sms.TYPE,
                Telephony.Sms.READ,
                Telephony.Sms.THREAD_ID
            ),
            null,
            null,
            "${Telephony.Sms.DATE} DESC"
        )?.use { c ->
            val addrIdx = c.getColumnIndex(Telephony.Sms.ADDRESS)
            val bodyIdx = c.getColumnIndex(Telephony.Sms.BODY)
            val dateIdx = c.getColumnIndex(Telephony.Sms.DATE)
            val typeIdx = c.getColumnIndex(Telephony.Sms.TYPE)
            val readIdx = c.getColumnIndex(Telephony.Sms.READ)
            val threadIdx = c.getColumnIndex(Telephony.Sms.THREAD_ID)
            while (c.moveToNext()) {
                records += SmsExportRecord(
                    address = if (addrIdx >= 0) c.getString(addrIdx).orEmpty() else "",
                    body = if (bodyIdx >= 0) c.getString(bodyIdx).orEmpty() else "",
                    dateMs = if (dateIdx >= 0) c.getLong(dateIdx) else 0L,
                    type = if (typeIdx >= 0) c.getInt(typeIdx) else 1,
                    read = if (readIdx >= 0) c.getInt(readIdx) else 1,
                    threadId = if (threadIdx >= 0) c.getLong(threadIdx) else 0L
                )
            }
        }
        jsonFile.parentFile?.mkdirs()
        jsonFile.writeText(json.encodeToString(records), Charsets.UTF_8)

        val xml = StringBuilder()
        xml.appendLine("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
        xml.appendLine("<smses count=\"${records.size}\">")
        for (r in records) {
            xml.appendLine(
                "  <sms address=\"${escapeXml(r.address)}\" date=\"${r.dateMs}\" type=\"${r.type}\" read=\"${r.read}\" body=\"${escapeXml(r.body)}\" />"
            )
        }
        xml.appendLine("</smses>")
        xmlFile.writeText(xml.toString(), Charsets.UTF_8)
        return records.size
    }

    /**
     * Saves picture and group messages. Attachments are returned to be copied straight from Android's
     * message store, so they never take up extra space on the phone.
     */
    fun exportMms(jsonFile: File, onProblem: (path: String) -> Unit): List<ScannedFileItem> {
        val resolver = context.contentResolver
        class Part(val id: Long, val type: String, val name: String, val text: String?)

        val parts = HashMap<Long, MutableList<Part>>()
        resolver.query(MMS_PARTS, arrayOf("_id", "mid", "ct", "name", "cl", "fn", "text"), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val type = c.getString(2).orEmpty().lowercase()
                if (type == "application/smil") continue // Only describes how to lay out the slides.
                val name = listOf(3, 4, 5).firstNotNullOfOrNull { i -> c.getString(i)?.takeIf { it.isNotBlank() } }.orEmpty()
                parts.getOrPut(c.getLong(1)) { mutableListOf() } += Part(c.getLong(0), type, name, c.getString(6))
            }
        } ?: error("MMS could not be read")

        val attachments = mutableListOf<ScannedFileItem>()
        val records = mutableListOf<MmsExportRecord>()
        resolver.query(
            Telephony.Mms.CONTENT_URI,
            arrayOf("_id", "thread_id", "date", "msg_box", "read", "sub", "sub_cs", "m_type"),
            null, null, "date DESC"
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val dateMs = c.getLong(2) * 1000L // Unlike SMS, MMS dates are in seconds.
                val texts = mutableListOf<String>()
                val files = mutableListOf<String>()
                val types = mutableListOf<String>()
                for (part in parts[id].orEmpty()) {
                    val uri = ContentUris.withAppendedId(MMS_PARTS, part.id)
                    if (part.type == "text/plain") {
                        val text = part.text
                            ?: runCatching { resolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull()
                        if (text != null) texts += text else onProblem("Messages/MMS/${part.id}.txt")
                        continue
                    }
                    val path = "MMS/${mmsFileName(part.id, part.name, part.type)}"
                    val size = runCatching {
                        resolver.openAssetFileDescriptor(uri, "r")?.use { fd ->
                            fd.length.takeIf { it >= 0 }
                                ?: fd.createInputStream().use { input -> CryptoEngine.copyAndHash(input, NullOutput) {}.first }
                        }
                    }.getOrNull()
                    if (size == null) {
                        onProblem("Messages/$path")
                        continue
                    }
                    files += path
                    types += part.type
                    attachments += ScannedFileItem(
                        category = BackupCategory.SMS,
                        file = File("/mms/$path"),
                        relativePath = "${BackupCategory.SMS.folderName}/$path",
                        sizeBytes = size,
                        lastModifiedMs = dateMs,
                        source = { resolver.openInputStream(uri) ?: throw FileNotFoundException(path) }
                    )
                }
                val people = readMmsPeople(id)
                records += MmsExportRecord(
                    id = id,
                    threadId = c.getLong(1),
                    dateMs = dateMs,
                    type = c.getInt(3),
                    read = c.getInt(4),
                    subject = decodeMmsSubject(c.getString(5), c.getInt(6)),
                    text = texts.joinToString("\n"),
                    from = people.filter { it.first == MMS_FROM }.map { it.second }.firstOrNull().orEmpty(),
                    to = people.filter { it.first != MMS_FROM }.map { it.second }.distinct(),
                    attachments = files,
                    attachmentTypes = types,
                    notDownloaded = c.getInt(7) == MMS_NOT_DOWNLOADED
                )
            }
        } ?: error("MMS could not be read")
        jsonFile.parentFile?.mkdirs()
        jsonFile.writeText(json.encodeToString(records), Charsets.UTF_8)
        return attachments
    }

    private fun readMmsPeople(messageId: Long): List<Pair<Int, String>> = runCatching {
        context.contentResolver.query(
            Uri.parse("content://mms/$messageId/addr"), arrayOf("type", "address"), null, null, null
        )?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val address = c.getString(1).orEmpty()
                    // Android's own placeholder for "this phone".
                    if (address.isNotBlank() && address != "insert-address-token") add(c.getInt(0) to address)
                }
            }
        }
    }.getOrNull().orEmpty()

    fun exportCallLogs(jsonFile: File, csvFile: File): Int {
        val records = mutableListOf<CallLogExportRecord>()
        context.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(
                CallLog.Calls.NUMBER,
                CallLog.Calls.CACHED_NAME,
                CallLog.Calls.DATE,
                CallLog.Calls.DURATION,
                CallLog.Calls.TYPE
            ),
            null,
            null,
            "${CallLog.Calls.DATE} DESC"
        )?.use { c ->
            val numIdx = c.getColumnIndex(CallLog.Calls.NUMBER)
            val nameIdx = c.getColumnIndex(CallLog.Calls.CACHED_NAME)
            val dateIdx = c.getColumnIndex(CallLog.Calls.DATE)
            val durIdx = c.getColumnIndex(CallLog.Calls.DURATION)
            val typeIdx = c.getColumnIndex(CallLog.Calls.TYPE)
            while (c.moveToNext()) {
                records += CallLogExportRecord(
                    number = if (numIdx >= 0) c.getString(numIdx).orEmpty() else "",
                    cachedName = if (nameIdx >= 0) c.getString(nameIdx) else null,
                    dateMs = if (dateIdx >= 0) c.getLong(dateIdx) else 0L,
                    durationSec = if (durIdx >= 0) c.getLong(durIdx) else 0L,
                    type = if (typeIdx >= 0) c.getInt(typeIdx) else 1
                )
            }
        }
        jsonFile.parentFile?.mkdirs()
        jsonFile.writeText(json.encodeToString(records), Charsets.UTF_8)

        val csv = StringBuilder()
        csv.appendLine("number,name,date_ms,duration_sec,type")
        for (r in records) {
            val safeName = (r.cachedName ?: "").replace("\"", "\"\"")
            csv.appendLine("\"${r.number}\",\"$safeName\",${r.dateMs},${r.durationSec},${r.type}")
        }
        csvFile.writeText(csv.toString(), Charsets.UTF_8)
        return records.size
    }

    fun exportCalendarIcs(icsFile: File): Int {
        val resolver = context.contentResolver
        val reminders = HashMap<Long, MutableList<Int>>()
        resolver.query(
            CalendarContract.Reminders.CONTENT_URI,
            arrayOf(CalendarContract.Reminders.EVENT_ID, CalendarContract.Reminders.MINUTES),
            null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                val minutes = c.getInt(1)
                if (minutes >= 0) reminders.getOrPut(c.getLong(0)) { mutableListOf() } += minutes
            }
        }

        class Row(val id: Long, val syncId: String?, val parentId: Long?, val parentSyncId: String?, val cancelled: Boolean, val event: CalendarEvent)

        val rows = mutableListOf<Row>()
        resolver.query(
            CalendarContract.Events.CONTENT_URI,
            arrayOf(
                CalendarContract.Events._ID,
                CalendarContract.Events.TITLE,
                CalendarContract.Events.DESCRIPTION,
                CalendarContract.Events.EVENT_LOCATION,
                CalendarContract.Events.DTSTART,
                CalendarContract.Events.DTEND,
                CalendarContract.Events.DURATION,
                CalendarContract.Events.ALL_DAY,
                CalendarContract.Events.EVENT_TIMEZONE,
                CalendarContract.Events.RRULE,
                CalendarContract.Events.EXRULE,
                CalendarContract.Events.RDATE,
                CalendarContract.Events.EXDATE,
                CalendarContract.Events.STATUS,
                CalendarContract.Events._SYNC_ID,
                CalendarContract.Events.ORIGINAL_ID,
                CalendarContract.Events.ORIGINAL_SYNC_ID,
                CalendarContract.Events.ORIGINAL_INSTANCE_TIME
            ),
            "${CalendarContract.Events.DELETED} != 1",
            null,
            "${CalendarContract.Events.DTSTART} ASC"
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val replaces = if (c.isNull(17)) null else c.getLong(17)
                // Dates before 1970 are negative, so only a missing one is skipped.
                val start = if (c.isNull(4)) replaces ?: continue else c.getLong(4)
                val allDay = c.getInt(7) == 1
                val length = (if (c.isNull(5)) null else c.getLong(5) - start)?.takeIf { it >= 0 }
                    ?: ICalendar.durationMs(c.getString(6))
                    ?: if (allDay) 86_400_000L else 3_600_000L
                val zone = if (allDay) "UTC" else c.getString(8)?.takeIf { it.isNotBlank() } ?: TimeZone.getDefault().id
                rows += Row(
                    id = id,
                    syncId = c.getString(14),
                    parentId = if (c.isNull(15)) null else c.getLong(15),
                    parentSyncId = c.getString(16),
                    cancelled = c.getInt(13) == CalendarContract.Events.STATUS_CANCELED && !c.isNull(13),
                    event = CalendarEvent(
                        uid = "stow-event-$id@local",
                        title = c.getString(1).orEmpty(),
                        startMs = start,
                        endMs = start + length,
                        allDay = allDay,
                        timeZone = zone,
                        description = c.getString(2).orEmpty(),
                        location = c.getString(3).orEmpty(),
                        rrule = c.getString(9).orEmpty(),
                        exrule = c.getString(10).orEmpty(),
                        extraDates = ICalendar.storedDates(c.getString(11), zone),
                        skippedDates = ICalendar.storedDates(c.getString(12), zone),
                        replacesMs = replaces,
                        reminderMinutes = reminders[id].orEmpty().distinct()
                    )
                )
            }
        } ?: error("Calendar could not be read")

        // A changed or removed occurrence is its own row that points at the repeating event.
        val byId = rows.associateBy { it.id }
        val bySyncId = rows.filter { it.syncId != null }.associateBy { it.syncId }
        val removed = HashMap<Long, MutableList<Long>>()
        val events = mutableListOf<CalendarEvent>()
        for (row in rows) {
            val replaces = row.event.replacesMs
            val parent = row.parentId?.let { byId[it] } ?: row.parentSyncId?.let { bySyncId[it] }
            when {
                replaces == null || parent == null || parent.id == row.id ->
                    if (!(row.cancelled && replaces != null)) events += row.event.copy(replacesMs = null)
                row.cancelled -> removed.getOrPut(parent.id) { mutableListOf() } += replaces
                else -> events += row.event.copy(uid = parent.event.uid)
            }
        }
        val complete = events.map { e ->
            val id = e.uid.removePrefix("stow-event-").removeSuffix("@local").toLong()
            val gone = removed[id]
            if (gone == null || e.replacesMs != null) e else e.copy(skippedDates = (e.skippedDates + gone).distinct())
        }
        icsFile.parentFile?.mkdirs()
        icsFile.bufferedWriter(Charsets.UTF_8).use { ICalendar.write(complete, it) }
        return complete.size
    }

    fun exportInstalledAppsInventory(outputFile: File): Int {
        val pm = context.packageManager
        val apps = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(0)
            }
        }.getOrDefault(emptyList())

        val records = mutableListOf<InstalledAppInventoryRecord>()
        for (app in apps) {
            val isSystem = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val isUpdated = (app.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            if (isSystem && !isUpdated) continue
            val pkgInfo = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(app.packageName, PackageManager.PackageInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(app.packageName, 0)
                }
            }.getOrNull()
            val apkSize = (app.publicSourceDir ?: app.sourceDir)?.let { File(it).length() } ?: 0L
            records += InstalledAppInventoryRecord(
                packageName = app.packageName,
                appName = runCatching { pm.getApplicationLabel(app).toString() }.getOrDefault(app.packageName),
                versionName = pkgInfo?.versionName ?: "unknown",
                versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pkgInfo?.longVersionCode ?: 0L
                } else {
                    @Suppress("DEPRECATION")
                    (pkgInfo?.versionCode ?: 0).toLong()
                },
                apkSizeBytes = apkSize
            )
        }
        outputFile.parentFile?.mkdirs()
        outputFile.writeText(json.encodeToString(records.sortedBy { it.appName.lowercase() }), Charsets.UTF_8)
        return records.size
    }

    /**
     * Imports contacts from a standard vCard 3.0 (.vcf) file back into Android Contacts,
     * skipping contacts whose name is already on the phone when skipDuplicates is true.
     */
    fun importContactsVcf(vcfFile: File, skipDuplicates: Boolean = true): ImportResult {
        val existingNames = if (skipDuplicates) loadExistingContactNames() else emptySet()
        var imported = 0
        var failed = 0
        vcfFile.bufferedReader(Charsets.UTF_8).use { reader ->
            for (card in VCard.read(reader)) {
                val name = card.displayName.ifBlank { listOf(card.name.given, card.name.family).joinToString(" ").trim() }
                if (name.isEmpty() || (skipDuplicates && name.lowercase() in existingNames)) continue
                val added = runCatching { insertContact(card.copy(displayName = name)) }.getOrDefault(false)
                if (added) imported++ else failed++
            }
        }
        return ImportResult(imported, failed)
    }

    /** Returns false when the contact, or its photo, could not be saved. */
    private fun insertContact(card: ContactCard): Boolean {
        val ops = arrayListOf(
            ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                .build()
        )
        fun add(mimeType: String, vararg values: Pair<String, Any?>) {
            val op = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, mimeType)
            for ((column, value) in values) if (value != null && value != "") op.withValue(column, value)
            ops += op.build()
        }
        fun type(item: Labelled<*>, types: Map<Int, String>, fallback: Int): Int =
            if (item.label.isNotBlank()) 0 else types.entries.firstOrNull { it.value == item.type }?.key ?: fallback

        val n = card.name
        // Stow 1.2.0 and older put the whole name in the "given" part; Android splits it better itself.
        val split = !n.isBlank() && n != PersonName(given = card.displayName)
        add(
            StructuredName.CONTENT_ITEM_TYPE,
            StructuredName.DISPLAY_NAME to card.displayName,
            StructuredName.FAMILY_NAME to n.family.takeIf { split },
            StructuredName.GIVEN_NAME to n.given.takeIf { split },
            StructuredName.MIDDLE_NAME to n.middle.takeIf { split },
            StructuredName.PREFIX to n.prefix.takeIf { split },
            StructuredName.SUFFIX to n.suffix.takeIf { split },
            StructuredName.PHONETIC_FAMILY_NAME to card.phonetic.family,
            StructuredName.PHONETIC_GIVEN_NAME to card.phonetic.given,
            StructuredName.PHONETIC_MIDDLE_NAME to card.phonetic.middle
        )
        card.nicknames.forEach { add(Nickname.CONTENT_ITEM_TYPE, Nickname.NAME to it) }
        card.phones.forEach {
            add(
                Phone.CONTENT_ITEM_TYPE,
                Phone.NUMBER to it.value,
                Phone.TYPE to type(it, PHONE_TYPES, Phone.TYPE_OTHER),
                Phone.LABEL to it.label
            )
        }
        card.emails.forEach {
            add(
                Email.CONTENT_ITEM_TYPE,
                Email.ADDRESS to it.value,
                Email.TYPE to type(it, EMAIL_TYPES, Email.TYPE_OTHER),
                Email.LABEL to it.label
            )
        }
        card.addresses.forEach {
            val a = it.value
            add(
                StructuredPostal.CONTENT_ITEM_TYPE,
                StructuredPostal.TYPE to type(it, POSTAL_TYPES, StructuredPostal.TYPE_OTHER),
                StructuredPostal.LABEL to it.label,
                StructuredPostal.POBOX to a.poBox,
                StructuredPostal.NEIGHBORHOOD to a.neighborhood,
                StructuredPostal.STREET to a.street,
                StructuredPostal.CITY to a.city,
                StructuredPostal.REGION to a.region,
                StructuredPostal.POSTCODE to a.postcode,
                StructuredPostal.COUNTRY to a.country
            )
        }
        if (listOf(card.company, card.department, card.jobTitle).any { it.isNotBlank() }) {
            add(
                Organization.CONTENT_ITEM_TYPE,
                Organization.TYPE to Organization.TYPE_WORK,
                Organization.COMPANY to card.company,
                Organization.DEPARTMENT to card.department,
                Organization.TITLE to card.jobTitle
            )
        }
        card.websites.forEach { add(Website.CONTENT_ITEM_TYPE, Website.URL to it, Website.TYPE to Website.TYPE_OTHER) }
        card.notes.forEach { add(Note.CONTENT_ITEM_TYPE, Note.NOTE to it) }
        card.dates.forEach {
            val kind = when {
                it.type == "BIRTHDAY" -> Event.TYPE_BIRTHDAY
                it.type == "ANNIVERSARY" -> Event.TYPE_ANNIVERSARY
                it.label.isNotBlank() -> 0
                else -> Event.TYPE_OTHER
            }
            add(Event.CONTENT_ITEM_TYPE, Event.START_DATE to it.value, Event.TYPE to kind, Event.LABEL to it.label)
        }

        val resolver = context.contentResolver
        val rawContact = resolver.applyBatch(ContactsContract.AUTHORITY, ops).firstOrNull()?.uri ?: return false
        val photo = card.photo ?: return true
        // Sent on its own, because a batch with a large photo could exceed Android's limit and lose the contact.
        return runCatching {
            resolver.insert(
                ContactsContract.Data.CONTENT_URI,
                ContentValues().apply {
                    put(ContactsContract.Data.RAW_CONTACT_ID, ContentUris.parseId(rawContact))
                    put(ContactsContract.Data.MIMETYPE, Photo.CONTENT_ITEM_TYPE)
                    put(Photo.PHOTO, photo)
                }
            )
        }.getOrNull() != null
    }

    /**
     * Restores call log entries directly into Android's CallLog provider (requires WRITE_CALL_LOG),
     * skipping entries with an identical (number, dateMs) pair already present.
     */
    fun importCallLogsJson(jsonFile: File, skipDuplicates: Boolean = true): ImportResult {
        val records = runCatching {
            json.decodeFromString<List<CallLogExportRecord>>(jsonFile.readText(Charsets.UTF_8))
        }.getOrElse { return ImportResult(0, 1) }
        return importCallLogs(records, skipDuplicates)
    }

    fun importCallLogs(records: List<CallLogExportRecord>, skipDuplicates: Boolean = true): ImportResult {
        val existingKeys = if (skipDuplicates) loadExistingCallLogKeys() else emptySet()
        var imported = 0
        var failed = 0
        for (rec in records) {
            val key = "${rec.number}|${rec.dateMs}"
            if (skipDuplicates && key in existingKeys) continue
            val values = ContentValues().apply {
                put(CallLog.Calls.NUMBER, rec.number)
                if (!rec.cachedName.isNullOrBlank()) put(CallLog.Calls.CACHED_NAME, rec.cachedName)
                put(CallLog.Calls.DATE, rec.dateMs)
                put(CallLog.Calls.DURATION, rec.durationSec)
                put(CallLog.Calls.TYPE, rec.type)
                put(CallLog.Calls.NEW, 0)
            }
            if (insert(CallLog.Calls.CONTENT_URI, values) != null) imported++ else failed++
        }
        return ImportResult(imported, failed)
    }

    /**
     * Imports events from a standard iCalendar (.ics) file into the first calendar Stow may write to,
     * creating one on the phone if there is none. Events with the same title and start are skipped
     * when skipDuplicates is true.
     */
    fun importCalendarIcs(icsFile: File, skipDuplicates: Boolean = true): ImportResult {
        var failed = 0
        val events = icsFile.bufferedReader(Charsets.UTF_8).use { reader -> ICalendar.read(reader) { failed++ } }
        if (events.isEmpty()) return ImportResult(0, failed)
        val calendarId = findWritableCalendarId() ?: createLocalCalendar() ?: return ImportResult(0, failed + events.size)
        val existing = if (skipDuplicates) loadExistingCalendarKeys() else emptySet()
        val replaced = events.filter { it.replacesMs != null }.groupBy({ it.uid }, { it.replacesMs!! })
        var imported = 0
        for (e in events) {
            if ("${e.title.lowercase()}|${e.startMs}" in existing) continue
            val values = ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, calendarId)
                put(CalendarContract.Events.TITLE, e.title)
                put(CalendarContract.Events.DESCRIPTION, e.description)
                put(CalendarContract.Events.EVENT_LOCATION, e.location)
                put(CalendarContract.Events.DTSTART, e.startMs)
                put(CalendarContract.Events.ALL_DAY, if (e.allDay) 1 else 0)
                put(
                    CalendarContract.Events.EVENT_TIMEZONE,
                    if (e.allDay || (e.repeats && e.timeZone != "UTC")) e.timeZone else TimeZone.getDefault().id
                )
                if (e.repeats) {
                    // Android wants a length, not an end, for repeating events.
                    val seconds = (e.endMs - e.startMs).coerceAtLeast(0) / 1000
                    put(CalendarContract.Events.DURATION, if (e.allDay) "P${(seconds / 86_400).coerceAtLeast(1)}D" else "P${seconds}S")
                    if (e.rrule.isNotBlank()) put(CalendarContract.Events.RRULE, e.rrule)
                    if (e.exrule.isNotBlank()) put(CalendarContract.Events.EXRULE, e.exrule)
                    if (e.extraDates.isNotEmpty()) put(CalendarContract.Events.RDATE, ICalendar.storeDates(e.extraDates))
                    // A changed occurrence is added as its own event, so it is left out of the series.
                    val skipped = e.skippedDates + replaced[e.uid].orEmpty()
                    if (skipped.isNotEmpty()) put(CalendarContract.Events.EXDATE, ICalendar.storeDates(skipped))
                } else {
                    put(CalendarContract.Events.DTEND, e.endMs)
                }
            }
            val uri = insert(CalendarContract.Events.CONTENT_URI, values)
            if (uri == null) {
                failed++
                continue
            }
            imported++
            for (minutes in e.reminderMinutes) {
                insert(
                    CalendarContract.Reminders.CONTENT_URI,
                    ContentValues().apply {
                        put(CalendarContract.Reminders.EVENT_ID, ContentUris.parseId(uri))
                        put(CalendarContract.Reminders.MINUTES, minutes)
                        put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
                    }
                )
            }
        }
        return ImportResult(imported, failed)
    }

    private fun insert(uri: Uri, values: ContentValues): Uri? =
        runCatching { context.contentResolver.insert(uri, values) }.getOrNull()

    private fun loadExistingContactNames(): Set<String> {
        val set = mutableSetOf<String>()
        runCatching {
            context.contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
                null, null, null
            )?.use { c ->
                val idx = c.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
                while (c.moveToNext()) {
                    c.getString(idx)?.trim()?.lowercase()?.let { set += it }
                }
            }
        }
        return set
    }

    private fun loadExistingCallLogKeys(): Set<String> {
        val set = mutableSetOf<String>()
        runCatching {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DATE),
                null, null, null
            )?.use { c ->
                val nIdx = c.getColumnIndex(CallLog.Calls.NUMBER)
                val dIdx = c.getColumnIndex(CallLog.Calls.DATE)
                while (c.moveToNext()) {
                    val num = if (nIdx >= 0) c.getString(nIdx).orEmpty() else ""
                    val date = if (dIdx >= 0) c.getLong(dIdx) else 0L
                    set += "$num|$date"
                }
            }
        }
        return set
    }

    private fun loadExistingCalendarKeys(): Set<String> {
        val set = mutableSetOf<String>()
        runCatching {
            context.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                arrayOf(CalendarContract.Events.TITLE, CalendarContract.Events.DTSTART),
                "${CalendarContract.Events.DELETED} != 1", null, null
            )?.use { c ->
                val tIdx = c.getColumnIndex(CalendarContract.Events.TITLE)
                val sIdx = c.getColumnIndex(CalendarContract.Events.DTSTART)
                while (c.moveToNext()) {
                    val title = if (tIdx >= 0) c.getString(tIdx).orEmpty().lowercase() else ""
                    val start = if (sIdx >= 0) c.getLong(sIdx) else 0L
                    set += "$title|$start"
                }
            }
        }
        return set
    }

    private fun findWritableCalendarId(): Long? {
        fun find(order: String?) = runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf(CalendarContract.Calendars._ID),
                "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?",
                arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
                order
            )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
        }.getOrNull()
        return find("${CalendarContract.Calendars.IS_PRIMARY} DESC") ?: find(null)
    }

    /** A calendar that lives only on this phone. Phones without a calendar account have none. */
    private fun createLocalCalendar(): Long? {
        val name = "Stow"
        // Android only lets a "sync adapter" add calendars; any app may act as one for local calendars.
        val uri = CalendarContract.Calendars.CONTENT_URI.buildUpon()
            .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, name)
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            .build()
        val values = ContentValues().apply {
            put(CalendarContract.Calendars.ACCOUNT_NAME, name)
            put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(CalendarContract.Calendars.NAME, name)
            put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, name)
            put(CalendarContract.Calendars.CALENDAR_COLOR, 0xFF165B52.toInt())
            put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER)
            put(CalendarContract.Calendars.OWNER_ACCOUNT, name)
            put(CalendarContract.Calendars.CALENDAR_TIME_ZONE, TimeZone.getDefault().id)
            put(CalendarContract.Calendars.VISIBLE, 1)
            put(CalendarContract.Calendars.SYNC_EVENTS, 1)
        }
        return insert(uri, values)?.let { ContentUris.parseId(it) }
    }

    private fun escapeXml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    companion object {
        private val MMS_PARTS: Uri by lazy { Uri.parse("content://mms/part") }
        private const val MMS_FROM = 137
        private const val MMS_NOT_DOWNLOADED = 130
        private const val UTF_8_MIB = 106

        private val PHONE_TYPES = mapOf(
            Phone.TYPE_HOME to "HOME",
            Phone.TYPE_MOBILE to "CELL",
            Phone.TYPE_WORK to "WORK",
            Phone.TYPE_FAX_WORK to "WORK,FAX",
            Phone.TYPE_FAX_HOME to "HOME,FAX",
            Phone.TYPE_PAGER to "PAGER",
            Phone.TYPE_MAIN to "MAIN",
            Phone.TYPE_OTHER_FAX to "FAX",
            Phone.TYPE_WORK_MOBILE to "WORK,CELL"
        )
        private val EMAIL_TYPES = mapOf(Email.TYPE_HOME to "HOME", Email.TYPE_WORK to "WORK", Email.TYPE_MOBILE to "CELL")
        private val POSTAL_TYPES = mapOf(StructuredPostal.TYPE_HOME to "HOME", StructuredPostal.TYPE_WORK to "WORK")

        /** Android hands out UTF-8 subjects as if every byte were a letter of its own. */
        fun decodeMmsSubject(stored: String?, charset: Int): String =
            if (stored != null && charset == UTF_8_MIB) stored.toByteArray(Charsets.ISO_8859_1).decodeToString()
            else stored.orEmpty()

        /** A safe file name that stays the same in every backup. */
        fun mmsFileName(partId: Long, name: String, mimeType: String): String {
            val safe = name.substringAfterLast('/').replace(Regex("[^\\p{L}\\p{M}\\p{N}._ -]"), "_").trim(' ', '.').takeLast(80)
            val hasExtension = Regex(".+\\.[A-Za-z0-9]{2,5}").matches(safe)
            val extension = when (val sub = mimeType.substringAfter('/').substringBefore(';').trim()) {
                "jpeg" -> "jpg"
                "3gpp" -> "3gp"
                "x-vcard" -> "vcf"
                "x-vcalendar" -> "ics"
                "mpeg" -> if (mimeType.startsWith("audio")) "mp3" else "mpg"
                else -> sub.filter { it in 'a'..'z' || it in '0'..'9' }.take(8).ifEmpty { "bin" }
            }
            val base = listOf(partId.toString(), safe).filter { it.isNotEmpty() }.joinToString("-")
            return if (hasExtension) base else "$base.$extension"
        }

        private object NullOutput : OutputStream() {
            override fun write(b: Int) = Unit
            override fun write(b: ByteArray, off: Int, len: Int) = Unit
        }
    }
}
