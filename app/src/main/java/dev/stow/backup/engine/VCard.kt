package dev.stow.backup.engine

import java.io.Reader
import java.util.Base64

/** A phone number, address and so on, with its kind ("HOME", "WORK"…) or the user's own label. */
data class Labelled<T>(val value: T, val type: String = "", val label: String = "")

data class PersonName(
    val family: String = "",
    val given: String = "",
    val middle: String = "",
    val prefix: String = "",
    val suffix: String = ""
) {
    fun isBlank() = listOf(family, given, middle, prefix, suffix).all { it.isBlank() }
}

data class PostalAddress(
    val poBox: String = "",
    val neighborhood: String = "",
    val street: String = "",
    val city: String = "",
    val region: String = "",
    val postcode: String = "",
    val country: String = ""
)

data class ContactCard(
    val displayName: String,
    val name: PersonName = PersonName(),
    /** Family, given and middle name as pronounced; used for sorting in Japanese. */
    val phonetic: PersonName = PersonName(),
    val nicknames: List<String> = emptyList(),
    val phones: List<Labelled<String>> = emptyList(),
    val emails: List<Labelled<String>> = emptyList(),
    val addresses: List<Labelled<PostalAddress>> = emptyList(),
    val company: String = "",
    val department: String = "",
    val jobTitle: String = "",
    val websites: List<String> = emptyList(),
    val notes: List<String> = emptyList(),
    /** Dates such as "1990-05-01", or "--05-01" without a year. Kinds: BIRTHDAY, ANNIVERSARY, OTHER. */
    val dates: List<Labelled<String>> = emptyList(),
    val photo: ByteArray? = null
)

/** Reads and writes contacts as vCard 3.0, which other phones and computers can open too. */
object VCard {
    private const val LABEL = "X-LABEL"

    fun write(card: ContactCard, out: Appendable) {
        fun line(name: String, value: String) {
            out.append(name).append(':').append(value).append('\n')
        }
        fun text(name: String, value: String) {
            if (value.isNotBlank()) line(name, TextLines.escape(value))
        }
        fun params(item: Labelled<*>): String {
            val label = TextLines.paramText(item.label)
            return (if (item.type.isBlank()) "" else ";TYPE=${item.type}") +
                (if (label.isEmpty()) "" else ";$LABEL=\"$label\"")
        }
        fun parts(vararg values: String) = values.joinToString(";") { TextLines.escape(it) }

        line("BEGIN", "VCARD")
        line("VERSION", "3.0")
        line("FN", TextLines.escape(card.displayName))
        val n = if (card.name.isBlank()) PersonName(given = card.displayName) else card.name
        line("N", parts(n.family, n.given, n.middle, n.prefix, n.suffix))
        text("X-PHONETIC-LAST-NAME", card.phonetic.family)
        text("X-PHONETIC-FIRST-NAME", card.phonetic.given)
        text("X-PHONETIC-MIDDLE-NAME", card.phonetic.middle)
        card.nicknames.forEach { text("NICKNAME", it) }
        card.phones.forEach { line("TEL${params(it)}", it.value.replace("\n", " ")) }
        card.emails.forEach { line("EMAIL${params(it)}", it.value.replace("\n", " ")) }
        card.addresses.forEach {
            val a = it.value
            line(
                "ADR${params(it)}",
                parts(a.poBox, a.neighborhood, a.street, a.city, a.region, a.postcode, a.country)
            )
        }
        if (card.company.isNotBlank() || card.department.isNotBlank()) line("ORG", parts(card.company, card.department))
        text("TITLE", card.jobTitle)
        card.websites.forEach { text("URL", it) }
        card.notes.forEach { text("NOTE", it) }
        card.dates.forEach {
            when (it.type) {
                "BIRTHDAY" -> text("BDAY", it.value)
                "ANNIVERSARY" -> text("X-ANNIVERSARY", it.value)
                else -> text("X-STOW-DATE${params(it.copy(type = ""))}", it.value)
            }
        }
        card.photo?.let { bytes ->
            val png = bytes.size > 3 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte()
            val data = "PHOTO;ENCODING=b;TYPE=${if (png) "PNG" else "JPEG"}:" + Base64.getEncoder().encodeToString(bytes)
            data.chunked(74).forEachIndexed { i, chunk ->
                if (i > 0) out.append(' ')
                out.append(chunk).append('\n')
            }
        }
        line("END", "VCARD")
    }

    fun read(reader: Reader): Sequence<ContactCard> = sequence {
        var card: ContactCard? = null
        for (l in TextLines.read(reader)) {
            if (l.name == "BEGIN") {
                card = ContactCard("")
                continue
            }
            val c = card ?: continue
            if (l.name == "END") {
                yield(c)
                card = null
                continue
            }
            card = with(l, c)
        }
    }

    private fun with(l: TextLine, c: ContactCard): ContactCard {
        val text = TextLines.unescape(l.value).trim()
        if (text.isEmpty()) return c
        fun <T> labelled(value: T, kinds: List<String>) =
            Labelled(value, kinds.filter { l.hasType(it) }.joinToString(","), l.param(LABEL).orEmpty())
        return when (l.name) {
            "FN" -> c.copy(displayName = text)
            "N" -> {
                val p = TextLines.split(l.value, ';').map { it.trim() } + List(5) { "" }
                val name = PersonName(p[0], p[1], p[2], p[3], p[4])
                c.copy(name = name)
            }
            "X-PHONETIC-LAST-NAME" -> c.copy(phonetic = c.phonetic.copy(family = text))
            "X-PHONETIC-FIRST-NAME" -> c.copy(phonetic = c.phonetic.copy(given = text))
            "X-PHONETIC-MIDDLE-NAME" -> c.copy(phonetic = c.phonetic.copy(middle = text))
            "NICKNAME" -> c.copy(nicknames = c.nicknames + text)
            "TEL" -> c.copy(phones = c.phones + labelled(text, listOf("HOME", "WORK", "CELL", "FAX", "PAGER", "MAIN")))
            "EMAIL" -> c.copy(emails = c.emails + labelled(text, listOf("HOME", "WORK", "CELL")))
            "ADR" -> {
                val p = TextLines.split(l.value, ';').map { it.trim() } + List(7) { "" }
                val address = PostalAddress(p[0], p[1], p[2], p[3], p[4], p[5], p[6])
                c.copy(addresses = c.addresses + labelled(address, listOf("HOME", "WORK")))
            }
            "ORG" -> {
                val p = TextLines.split(l.value, ';') + ""
                c.copy(company = p[0].trim(), department = p[1].trim())
            }
            "TITLE" -> c.copy(jobTitle = text)
            "URL" -> c.copy(websites = c.websites + text)
            "NOTE" -> c.copy(notes = c.notes + text)
            "BDAY" -> c.copy(dates = c.dates + Labelled(text, "BIRTHDAY"))
            "X-ANNIVERSARY" -> c.copy(dates = c.dates + Labelled(text, "ANNIVERSARY"))
            "X-STOW-DATE" -> c.copy(dates = c.dates + Labelled(text, "OTHER", l.param(LABEL).orEmpty()))
            "PHOTO" -> {
                val bytes = if (l.param("ENCODING")?.startsWith("b", ignoreCase = true) == true) {
                    runCatching { Base64.getMimeDecoder().decode(l.value) }.getOrNull()
                } else {
                    null
                }
                c.copy(photo = bytes ?: c.photo)
            }
            else -> c
        }
    }
}
