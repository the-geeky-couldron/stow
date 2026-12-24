package dev.stow.backup

import dev.stow.backup.data.model.BackupCategory
import dev.stow.backup.util.Strings
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguagesTest {
    private val languages = Strings.LANGUAGES.map { it.first }
    private val english = TestStrings.read("en")

    /** The app's own name is the same everywhere. */
    private val translated = english.single.keys - "app_name"

    /** The plural forms Android asks for in each language. */
    private val forms = mapOf(
        "ar" to setOf("zero", "one", "two", "few", "many", "other"),
        "ru" to setOf("one", "few", "many", "other"),
        "es" to setOf("one", "many", "other"),
        "fr" to setOf("one", "many", "other"),
        "it" to setOf("one", "many", "other"),
        "pt" to setOf("one", "many", "other"),
        "zh" to setOf("other"),
        "ja" to setOf("other"),
        "vi" to setOf("other"),
        "id" to setOf("other")
    )

    private fun placeholders(text: String) =
        Regex("""%(?:\d\$)?[sd]|%%""").findAll(text).map { it.value }.sorted().toList()

    @Test
    fun everyLanguageHasEveryText() {
        assertEquals(16, languages.size)
        for (language in languages) {
            val texts = TestStrings.read(language)
            assertEquals(language, translated, texts.single.keys - "app_name")
            assertEquals(language, english.plural.keys, texts.plural.keys)
            assertEquals(language, texts.single["language_tag"])
            val blank = texts.single.filterValues { it.isBlank() }.keys
            assertTrue("$language: $blank", blank.isEmpty())
        }
    }

    @Test
    fun placeholdersMatchAndEveryTextCanBeFilledIn() {
        for (language in languages) {
            val texts = TestStrings.read(language)
            val locale = Locale.forLanguageTag("$language-u-nu-latn")
            for ((name, text) in texts.single) {
                val expected = english.single.getValue(name)
                assertEquals("$language $name", placeholders(expected), placeholders(text))
                fill(locale, text)
            }
            for ((name, items) in texts.plural) for ((quantity, text) in items) {
                val expected = english.plural.getValue(name).getValue("other")
                assertEquals("$language $name $quantity", placeholders(expected), placeholders(text))
                fill(locale, text)
            }
        }
    }

    private fun fill(locale: Locale, text: String) {
        val number = text.contains(Regex("""%(\d\$)?d"""))
        val args = Array<Any>(4) { if (number) 3 else "x" }
        if (placeholders(text).isNotEmpty()) String.format(locale, text, *args)
    }

    @Test
    fun pluralFormsAreComplete() {
        for (language in languages) for ((name, items) in TestStrings.read(language).plural) {
            assertEquals("$language $name", forms[language] ?: setOf("one", "other"), items.keys)
        }
    }

    @Test
    fun systemLanguageListMatchesThePicker() {
        val listed = Regex("""android:name="(\w+)"""")
            .findAll(File(TestStrings.resources, "xml/locales_config.xml").readText()).map { it.groupValues[1] }.toList()
        assertEquals(languages, listed)
    }

    /** Backups must stay readable whatever language made them. */
    @Test
    fun folderNamesNeverFollowTheLanguage() {
        val before = Strings.lookup
        try {
            Strings.lookup = { _, _ -> "translated" }
            val folders = BackupCategory.entries.map { it.folderName }
            assertTrue(folders.toString(), folders.none { "translated" in it } && "Contacts" in folders)
            assertEquals("translated", BackupCategory.CONTACTS.title)
        } finally {
            Strings.lookup = before
        }
    }
}
