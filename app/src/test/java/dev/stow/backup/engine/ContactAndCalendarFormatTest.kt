package dev.stow.backup.engine

import java.util.TimeZone
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactAndCalendarFormatTest {
    private fun roundTrip(card: ContactCard) =
        VCard.read(StringBuilder().also { VCard.write(card, it) }.toString().reader()).single()

    private fun roundTrip(vararg events: CalendarEvent) =
        ICalendar.read(StringBuilder().also { ICalendar.write(events.toList(), it) }.toString().reader())

    @Test
    fun everyContactDetailComesBack() {
        val photo = ByteArray(5000) { (it * 31).toByte() }
        val card = ContactCard(
            displayName = "Dr. Ada; Lovelace, \\n PhD",
            name = PersonName("Lovelace", "Ada", "King", "Dr.", "PhD"),
            phonetic = PersonName("ラブレス", "エイダ", ""),
            nicknames = listOf("Addie"),
            phones = listOf(
                Labelled("+44 20 1", "WORK,FAX"), Labelled("123", "CELL"), Labelled("456", label = "Summer house")
            ),
            emails = listOf(Labelled("ada@example.com", "HOME")),
            addresses = listOf(Labelled(PostalAddress(street = "1 Main St\nFlat 2; rear", city = "London", country = "UK"), "HOME")),
            company = "Engines; Ltd",
            department = "Maths",
            jobTitle = "Analyst",
            websites = listOf("https://example.com/a?b=1;c"),
            notes = listOf("Line one\nC:\\new, folder"),
            dates = listOf(
                Labelled("--12-10", "BIRTHDAY"), Labelled("1835-07-08", "ANNIVERSARY"), Labelled("2020-01-01", "OTHER", "First met")
            ),
            photo = photo
        )
        val back = roundTrip(card)
        assertArrayEquals(photo, back.photo)
        assertEquals(card.copy(photo = null), back.copy(photo = null))
    }

    @Test
    fun contactsFromOlderVersionsStillRead() {
        val old = "BEGIN:VCARD\nVERSION:3.0\nFN:Bo\\, Li\nN:;Bo\\, Li;;;\nTEL;TYPE=CELL:1\nEMAIL;TYPE=INTERNET:b@x.y\nEND:VCARD\n"
        val card = VCard.read(old.reader()).single()
        assertEquals("Bo, Li", card.displayName)
        assertEquals(PersonName(given = "Bo, Li"), card.name)
        assertEquals(listOf(Labelled("1", "CELL")), card.phones)
        assertEquals("b@x.y", card.emails.single().value)
    }

    @Test
    fun repeatingEventsKeepTheirRulesAndLocalTime() {
        val berlin = ICalendar.instant("20240108T090000", "Europe/Berlin")!!
        val weekly = CalendarEvent(
            uid = "stow-event-1@local", title = "Stand-up", startMs = berlin, endMs = berlin + 900_000,
            timeZone = "Europe/Berlin", rrule = "FREQ=WEEKLY;BYDAY=MO", description = "Room 1, bring\nnotes",
            skippedDates = listOf(berlin + 7 * 86_400_000L), reminderMinutes = listOf(10, 1440)
        )
        val moved = CalendarEvent(
            uid = weekly.uid, title = "Stand-up (late)", startMs = berlin + 15 * 86_400_000L, endMs = berlin + 15 * 86_400_000L + 900_000,
            replacesMs = berlin + 14 * 86_400_000L
        )
        val text = StringBuilder().also { ICalendar.write(listOf(weekly), it) }.toString()
        assertTrue(text, "DTSTART;TZID=Europe/Berlin:20240108T090000" in text)
        assertEquals(listOf(weekly, moved), roundTrip(weekly, moved))
    }

    @Test
    fun birthdaysBefore1970StayOnTheirDay() {
        val zone = TimeZone.getDefault()
        try {
            for (id in listOf("America/Los_Angeles", "Asia/Tokyo")) {
                TimeZone.setDefault(TimeZone.getTimeZone(id))
                val day = ICalendar.instant("19650330", null)!!
                val birthday = CalendarEvent("stow-event-2@local", "Mum", day, day + 86_400_000L, allDay = true, rrule = "FREQ=YEARLY")
                assertEquals(birthday, roundTrip(birthday).single())
            }
        } finally {
            TimeZone.setDefault(zone)
        }
    }

    @Test
    fun androidsOwnDateAndLengthFormatsAreUnderstood() {
        assertEquals(3_600_000L, ICalendar.durationMs("P3600S"))
        assertEquals(3_600_000L, ICalendar.durationMs("PT1H"))
        assertEquals(86_400_000L, ICalendar.durationMs("P1D"))
        assertEquals(-900_000L, ICalendar.durationMs("-PT15M"))
        assertEquals(null, ICalendar.durationMs("P"))
        assertEquals(null, ICalendar.durationMs(null))
        val nine = ICalendar.instant("20240701T070000Z", null)!!
        assertEquals(listOf(nine), ICalendar.storedDates("Europe/Berlin;20240701T090000", "UTC"))
        assertEquals(listOf(nine), ICalendar.storedDates("20240701T090000", "Europe/Berlin"))
        assertEquals("20240701T070000Z", ICalendar.storeDates(listOf(nine, nine)))
    }

    @Test
    fun unreadableEventsAreCounted() {
        var bad = 0
        val text = "BEGIN:VEVENT\nSUMMARY:No date\nEND:VEVENT\nBEGIN:VEVENT\nDTSTART:20240101T000000Z\nSUMMARY:Fine\nEND:VEVENT\n"
        assertEquals(listOf("Fine"), ICalendar.read(text.reader()) { bad++ }.map { it.title })
        assertEquals(1, bad)
    }

    @Test
    fun attachmentNamesAreSafeAndStable() {
        assertEquals("7-IMG_1.jpg", StructuredDataExporter.mmsFileName(7, "IMG_1.jpg", "image/jpeg"))
        assertEquals("8.jpg", StructuredDataExporter.mmsFileName(8, "", "image/jpeg"))
        assertEquals("9-passwd.png", StructuredDataExporter.mmsFileName(9, "../../etc/passwd", "image/png"))
        assertEquals("10-фото.jpg", StructuredDataExporter.mmsFileName(10, "фото.jpg", "image/jpeg"))
        assertEquals("héé", StructuredDataExporter.decodeMmsSubject(String("héé".toByteArray(), Charsets.ISO_8859_1), 106))
    }
}
