package dev.stow.backup.engine

import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.CalendarContract
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Telephony
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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
        val sb = StringBuilder()
        var count = 0
        val resolver = context.contentResolver
        resolver.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
            null,
            null,
            "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} ASC"
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(ContactsContract.Contacts._ID)
            val nameIdx = cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
            while (cursor.moveToNext()) {
                val id = cursor.getString(idIdx) ?: continue
                val name = cursor.getString(nameIdx).orEmpty().ifBlank { "Unnamed Contact" }
                val phones = mutableListOf<String>()
                val emails = mutableListOf<String>()

                resolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                    "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
                    arrayOf(id),
                    null
                )?.use { pCur ->
                    val numIdx = pCur.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    while (pCur.moveToNext()) {
                        pCur.getString(numIdx)?.takeIf { it.isNotBlank() }?.let { phones += it }
                    }
                }

                resolver.query(
                    ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                    arrayOf(ContactsContract.CommonDataKinds.Email.ADDRESS),
                    "${ContactsContract.CommonDataKinds.Email.CONTACT_ID} = ?",
                    arrayOf(id),
                    null
                )?.use { eCur ->
                    val mailIdx = eCur.getColumnIndex(ContactsContract.CommonDataKinds.Email.ADDRESS)
                    while (eCur.moveToNext()) {
                        eCur.getString(mailIdx)?.takeIf { it.isNotBlank() }?.let { emails += it }
                    }
                }

                sb.appendLine("BEGIN:VCARD")
                sb.appendLine("VERSION:3.0")
                sb.appendLine("FN:${escapeVCard(name)}")
                sb.appendLine("N:;${escapeVCard(name)};;;")
                phones.distinct().forEach { sb.appendLine("TEL;TYPE=CELL:$it") }
                emails.distinct().forEach { sb.appendLine("EMAIL;TYPE=INTERNET:$it") }
                sb.appendLine("END:VCARD")
                count++
            }
        }
        outputFile.parentFile?.mkdirs()
        outputFile.writeText(sb.toString(), Charsets.UTF_8)
        return count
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
        val fmt = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val sb = StringBuilder()
        sb.appendLine("BEGIN:VCALENDAR")
        sb.appendLine("VERSION:2.0")
        sb.appendLine("PRODID:-//Stow Android Backup//EN")
        var count = 0

        context.contentResolver.query(
            CalendarContract.Events.CONTENT_URI,
            arrayOf(
                CalendarContract.Events._ID,
                CalendarContract.Events.TITLE,
                CalendarContract.Events.DESCRIPTION,
                CalendarContract.Events.EVENT_LOCATION,
                CalendarContract.Events.DTSTART,
                CalendarContract.Events.DTEND
            ),
            "${CalendarContract.Events.DELETED} != 1",
            null,
            "${CalendarContract.Events.DTSTART} ASC"
        )?.use { c ->
            val idIdx = c.getColumnIndex(CalendarContract.Events._ID)
            val titleIdx = c.getColumnIndex(CalendarContract.Events.TITLE)
            val descIdx = c.getColumnIndex(CalendarContract.Events.DESCRIPTION)
            val locIdx = c.getColumnIndex(CalendarContract.Events.EVENT_LOCATION)
            val startIdx = c.getColumnIndex(CalendarContract.Events.DTSTART)
            val endIdx = c.getColumnIndex(CalendarContract.Events.DTEND)
            while (c.moveToNext()) {
                val id = if (idIdx >= 0) c.getLong(idIdx) else count.toLong()
                val title = if (titleIdx >= 0) c.getString(titleIdx).orEmpty() else "Event"
                val desc = if (descIdx >= 0) c.getString(descIdx).orEmpty() else ""
                val loc = if (locIdx >= 0) c.getString(locIdx).orEmpty() else ""
                val start = if (startIdx >= 0) c.getLong(startIdx) else 0L
                val end = if (endIdx >= 0) c.getLong(endIdx).let { if (it > start) it else start + 3_600_000L } else start + 3_600_000L
                if (start <= 0L) continue

                sb.appendLine("BEGIN:VEVENT")
                sb.appendLine("UID:stow-event-$id@local")
                sb.appendLine("DTSTART:${fmt.format(Date(start))}")
                sb.appendLine("DTEND:${fmt.format(Date(end))}")
                sb.appendLine("SUMMARY:${escapeIcs(title)}")
                if (desc.isNotBlank()) sb.appendLine("DESCRIPTION:${escapeIcs(desc)}")
                if (loc.isNotBlank()) sb.appendLine("LOCATION:${escapeIcs(loc)}")
                sb.appendLine("END:VEVENT")
                count++
            }
        }
        sb.appendLine("END:VCALENDAR")
        icsFile.parentFile?.mkdirs()
        icsFile.writeText(sb.toString(), Charsets.UTF_8)
        return count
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
     * skipping exact duplicates by display name when skipDuplicates is true.
     */
    fun importContactsVcf(vcfFile: File, skipDuplicates: Boolean = true): Int {
        if (!vcfFile.exists()) return 0
        val existingNames = if (skipDuplicates) loadExistingContactNames() else emptySet()
        val lines = vcfFile.readLines(Charsets.UTF_8)
        var currentName: String? = null
        val phones = mutableListOf<String>()
        val emails = mutableListOf<String>()
        var imported = 0

        fun flushContact() {
            val name = currentName?.trim()?.let { unescapeVCard(it) }
            if (!name.isNullOrEmpty() && (!skipDuplicates || name.lowercase() !in existingNames)) {
                val ops = arrayListOf<ContentProviderOperation>()
                ops.add(
                    ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                        .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                        .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                        .build()
                )
                ops.add(
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(
                            ContactsContract.Data.MIMETYPE,
                            ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE
                        )
                        .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name)
                        .build()
                )
                phones.forEach { phone ->
                    ops.add(
                        ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                            .withValue(
                                ContactsContract.Data.MIMETYPE,
                                ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE
                            )
                            .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, phone)
                            .withValue(
                                ContactsContract.CommonDataKinds.Phone.TYPE,
                                ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
                            )
                            .build()
                    )
                }
                emails.forEach { email ->
                    ops.add(
                        ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                            .withValue(
                                ContactsContract.Data.MIMETYPE,
                                ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE
                            )
                            .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, email)
                            .withValue(
                                ContactsContract.CommonDataKinds.Email.TYPE,
                                ContactsContract.CommonDataKinds.Email.TYPE_HOME
                            )
                            .build()
                    )
                }
                runCatching {
                    context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
                    imported++
                }
            }
            currentName = null
            phones.clear()
            emails.clear()
        }

        for (raw in lines) {
            val line = raw.trim()
            when {
                line.equals("BEGIN:VCARD", ignoreCase = true) -> {
                    currentName = null; phones.clear(); emails.clear()
                }
                line.startsWith("FN:", ignoreCase = true) -> currentName = line.substringAfter(":")
                line.startsWith("TEL", ignoreCase = true) -> {
                    val v = line.substringAfter(":", "").trim()
                    if (v.isNotEmpty()) phones += v
                }
                line.startsWith("EMAIL", ignoreCase = true) -> {
                    val v = line.substringAfter(":", "").trim()
                    if (v.isNotEmpty()) emails += v
                }
                line.equals("END:VCARD", ignoreCase = true) -> flushContact()
            }
        }
        return imported
    }

    /**
     * Restores call log entries directly into Android's CallLog provider (requires WRITE_CALL_LOG),
     * skipping entries with an identical (number, dateMs) pair already present.
     */
    fun importCallLogsJson(jsonFile: File, skipDuplicates: Boolean = true): Int {
        if (!jsonFile.exists()) return 0
        val records = runCatching {
            json.decodeFromString<List<CallLogExportRecord>>(jsonFile.readText(Charsets.UTF_8))
        }.getOrDefault(emptyList())
        if (records.isEmpty()) return 0

        val existingKeys = if (skipDuplicates) loadExistingCallLogKeys() else emptySet()
        var imported = 0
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
            runCatching {
                context.contentResolver.insert(CallLog.Calls.CONTENT_URI, values)
                imported++
            }
        }
        return imported
    }

    /**
     * Imports events from a standard iCalendar (.ics) file into the first writable local calendar,
     * deduplicating by (summary, startMs) when skipDuplicates is true.
     */
    fun importCalendarIcs(icsFile: File, skipDuplicates: Boolean = true): Int {
        if (!icsFile.exists()) return 0
        val calendarId = findPrimaryCalendarId() ?: return 0
        val existingEvents = if (skipDuplicates) loadExistingCalendarKeys() else emptySet()
        val fmt = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        var summary: String? = null
        var desc: String? = null
        var loc: String? = null
        var dtStart: Long? = null
        var dtEnd: Long? = null
        var imported = 0

        for (raw in icsFile.readLines(Charsets.UTF_8)) {
            val line = raw.trim()
            when {
                line == "BEGIN:VEVENT" -> {
                    summary = null; desc = null; loc = null; dtStart = null; dtEnd = null
                }
                line.startsWith("SUMMARY:") -> summary = unescapeIcs(line.substringAfter("SUMMARY:"))
                line.startsWith("DESCRIPTION:") -> desc = unescapeIcs(line.substringAfter("DESCRIPTION:"))
                line.startsWith("LOCATION:") -> loc = unescapeIcs(line.substringAfter("LOCATION:"))
                line.startsWith("DTSTART:") -> dtStart = runCatching { fmt.parse(line.substringAfter("DTSTART:"))?.time }.getOrNull()
                line.startsWith("DTEND:") -> dtEnd = runCatching { fmt.parse(line.substringAfter("DTEND:"))?.time }.getOrNull()
                line == "END:VEVENT" -> {
                    val start = dtStart
                    val title = summary
                    if (start != null && !title.isNullOrBlank()) {
                        val key = "${title.lowercase()}|$start"
                        if (skipDuplicates && key in existingEvents) continue
                        val values = ContentValues().apply {
                            put(CalendarContract.Events.CALENDAR_ID, calendarId)
                            put(CalendarContract.Events.TITLE, title)
                            put(CalendarContract.Events.DESCRIPTION, desc ?: "")
                            put(CalendarContract.Events.EVENT_LOCATION, loc ?: "")
                            put(CalendarContract.Events.DTSTART, start)
                            put(CalendarContract.Events.DTEND, dtEnd ?: (start + 3_600_000L))
                            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
                        }
                        runCatching {
                            context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
                            imported++
                        }
                    }
                }
            }
        }
        return imported
    }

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

    private fun findPrimaryCalendarId(): Long? {
        return runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf(CalendarContract.Calendars._ID),
                "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?",
                arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
                "${CalendarContract.Calendars.IS_PRIMARY} DESC"
            )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
        }.getOrNull() ?: runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf(CalendarContract.Calendars._ID),
                "${CalendarContract.Calendars.VISIBLE} = 1",
                null,
                null
            )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
        }.getOrNull()
    }

    private fun escapeVCard(text: String): String =
        text.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\n", "\\n")

    private fun unescapeVCard(text: String): String =
        text.replace("\\n", "\n").replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\")

    private fun escapeIcs(text: String): String =
        text.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\n", "\\n")

    private fun unescapeIcs(text: String): String =
        text.replace("\\n", "\n").replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\")

    private fun escapeXml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}

