package dev.stow.backup.engine

import java.io.Reader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class CalendarEvent(
    val uid: String,
    val title: String,
    val startMs: Long,
    val endMs: Long,
    /** All-day events start and end at midnight UTC. */
    val allDay: Boolean = false,
    val timeZone: String = "UTC",
    val description: String = "",
    val location: String = "",
    /** Repeat rules, one per line, as Android stores them. */
    val rrule: String = "",
    val exrule: String = "",
    val extraDates: List<Long> = emptyList(),
    val skippedDates: List<Long> = emptyList(),
    /** Set when this event replaces one occurrence of the repeating event with the same [uid]. */
    val replacesMs: Long? = null,
    val reminderMinutes: List<Int> = emptyList()
) {
    val repeats: Boolean get() = rrule.isNotBlank() || extraDates.isNotEmpty()
}

/** Reads and writes calendar events as iCalendar, which other phones and computers can open too. */
object ICalendar {
    private val UTC: TimeZone = TimeZone.getTimeZone("UTC")

    private fun stamp(pattern: String, zone: TimeZone) =
        SimpleDateFormat(pattern, Locale.US).apply { timeZone = zone }

    private fun utc(ms: Long) = stamp("yyyyMMdd'T'HHmmss'Z'", UTC).format(Date(ms))
    private fun day(ms: Long) = stamp("yyyyMMdd", UTC).format(Date(ms))

    fun write(events: List<CalendarEvent>, out: Appendable) {
        fun line(name: String, value: String) {
            out.append(name).append(':').append(value).append('\n')
        }
        line("BEGIN", "VCALENDAR")
        line("VERSION", "2.0")
        line("PRODID", "-//Stow Android Backup//EN")
        for (e in events) {
            fun time(name: String, ms: Long) = when {
                e.allDay -> line("$name;VALUE=DATE", day(ms))
                // A weekly 9:00 meeting stays at 9:00 when the clocks change, so it needs its time zone.
                e.repeats && e.timeZone != "UTC" -> line(
                    "$name;TZID=${TextLines.paramText(e.timeZone)}",
                    stamp("yyyyMMdd'T'HHmmss", TimeZone.getTimeZone(e.timeZone)).format(Date(ms))
                )
                else -> line(name, utc(ms))
            }
            fun times(name: String, values: List<Long>) {
                if (values.isEmpty()) return
                if (e.allDay) line("$name;VALUE=DATE", values.joinToString(",") { day(it) })
                else line(name, values.joinToString(",") { utc(it) })
            }
            line("BEGIN", "VEVENT")
            line("UID", e.uid)
            time("DTSTART", e.startMs)
            time("DTEND", e.endMs)
            e.replacesMs?.let { times("RECURRENCE-ID", listOf(it)) }
            e.rrule.lines().filter { it.isNotBlank() }.forEach { line("RRULE", it.trim()) }
            e.exrule.lines().filter { it.isNotBlank() }.forEach { line("EXRULE", it.trim()) }
            times("RDATE", e.extraDates)
            times("EXDATE", e.skippedDates)
            line("SUMMARY", TextLines.escape(e.title))
            if (e.description.isNotBlank()) line("DESCRIPTION", TextLines.escape(e.description))
            if (e.location.isNotBlank()) line("LOCATION", TextLines.escape(e.location))
            for (minutes in e.reminderMinutes) {
                line("BEGIN", "VALARM")
                line("ACTION", "AUDIO")
                line("TRIGGER", "-PT${minutes}M")
                line("END", "VALARM")
            }
            line("END", "VEVENT")
        }
        line("END", "VCALENDAR")
    }

    /** Events that can't be understood are passed to [onBad] instead of disappearing. */
    fun read(reader: Reader, onBad: () -> Unit = {}): List<CalendarEvent> {
        val events = mutableListOf<CalendarEvent>()
        var fields: MutableList<TextLine>? = null
        var inAlarm = false
        for (l in TextLines.read(reader)) {
            when {
                l.name == "BEGIN" && l.value.trim() == "VEVENT" -> fields = mutableListOf()
                l.name == "END" && l.value.trim() == "VEVENT" -> {
                    val event = fields?.let { runCatching { build(it) }.getOrNull() }
                    if (event == null) onBad() else events += event
                    fields = null
                }
                l.name == "BEGIN" && l.value.trim() == "VALARM" -> inAlarm = true
                l.name == "END" && l.value.trim() == "VALARM" -> inAlarm = false
                inAlarm && l.name != "TRIGGER" -> Unit
                else -> fields?.add(l)
            }
        }
        return events
    }

    private fun build(lines: List<TextLine>): CalendarEvent? {
        fun first(name: String) = lines.firstOrNull { it.name == name }
        fun text(name: String) = first(name)?.let { TextLines.unescape(it.value) }.orEmpty()
        fun rules(name: String) = lines.filter { it.name == name }.joinToString("\n") { it.value.trim() }
        fun instants(name: String) = lines.filter { it.name == name }.flatMap { l ->
            l.value.split(',').mapNotNull { instant(it, l.param("TZID")) }
        }
        val startLine = first("DTSTART") ?: return null
        val start = instant(startLine.value, startLine.param("TZID")) ?: return null
        val allDay = 'T' !in startLine.value
        val end = first("DTEND")?.let { instant(it.value, it.param("TZID")) }
            ?: first("DURATION")?.let { l -> durationMs(l.value)?.let { start + it } }
            ?: (start + if (allDay) 86_400_000L else 3_600_000L)
        return CalendarEvent(
            uid = text("UID"),
            title = text("SUMMARY"),
            startMs = start,
            endMs = end,
            allDay = allDay,
            timeZone = if (allDay) "UTC" else startLine.param("TZID") ?: "UTC",
            description = text("DESCRIPTION"),
            location = text("LOCATION"),
            rrule = rules("RRULE"),
            exrule = rules("EXRULE"),
            extraDates = instants("RDATE"),
            skippedDates = instants("EXDATE"),
            replacesMs = instants("RECURRENCE-ID").firstOrNull(),
            reminderMinutes = lines.filter { it.name == "TRIGGER" }.mapNotNull { l ->
                durationMs(l.value)?.let { -it / 60_000L }?.takeIf { it >= 0 }?.toInt()
            }.distinct()
        )
    }

    /** "20240131", "20240131T090000Z", or a local time in [zone]. */
    fun instant(value: String, zone: String?): Long? {
        val v = value.trim()
        return runCatching {
            when {
                'T' !in v -> stamp("yyyyMMdd", UTC).parse(v)
                v.endsWith("Z") -> stamp("yyyyMMdd'T'HHmmss'Z'", UTC).parse(v)
                else -> stamp("yyyyMMdd'T'HHmmss", zone?.let { TimeZone.getTimeZone(it) } ?: TimeZone.getDefault()).parse(v)
            }?.time
        }.getOrNull()
    }

    /** Android keeps extra and skipped dates as "Europe/Berlin;20240101T090000,…" or "20240101T080000Z,…". */
    fun storedDates(stored: String?, eventZone: String): List<Long> =
        stored.orEmpty().lines().filter { it.isNotBlank() }.flatMap { line ->
            val zone = if (';' in line) line.substringBefore(';') else eventZone
            line.substringAfter(';').split(',').mapNotNull { instant(it, zone) }
        }

    fun storeDates(dates: List<Long>): String = dates.distinct().sorted().joinToString(",") { utc(it) }

    private val DURATION =
        Regex("""([+-]?)P(?:(\d+)W)?(?:(\d+)D)?T?(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?""")

    /** Understands both "PT3600S" and Android's "P3600S". */
    fun durationMs(value: String?): Long? {
        val m = DURATION.matchEntire(value?.trim().orEmpty()) ?: return null
        val (w, d, h, min, s) = m.groupValues.drop(2).map { it.ifEmpty { "0" }.toLong() }
        if (m.groupValues.drop(2).all { it.isEmpty() }) return null
        val seconds = (((w * 7 + d) * 24 + h) * 60 + min) * 60 + s
        return seconds * 1000L * if (m.groupValues[1] == "-") -1 else 1
    }
}
