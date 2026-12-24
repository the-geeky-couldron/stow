package dev.stow.backup

import dev.stow.backup.util.Strings
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** Reads the app's real language files, because plain JVM tests have no Android resources. */
object TestStrings {
    /** Texts by name, and plural forms by name and quantity, of one language file. */
    class Texts(val single: Map<String, String>, val plural: Map<String, Map<String, String>>)

    val resources: File = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    /** Android still keeps Indonesian under its old code. */
    fun read(language: String): Texts {
        val folder = when (language) {
            "en" -> "values"
            "id" -> "values-in"
            else -> "values-$language"
        }
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(resources, "$folder/strings.xml")).documentElement
        val single = elements(root, "string").associate { it.getAttribute("name") to unescape(it.textContent) }
        val plural = elements(root, "plurals").associate { entry ->
            entry.getAttribute("name") to elements(entry, "item").associate {
                it.getAttribute("quantity") to unescape(it.textContent)
            }
        }
        return Texts(single, plural)
    }

    /** Makes the app's own lookup answer in English. */
    fun useEnglish() {
        val texts = read("en")
        val names = names(R.string::class.java) + names(R.plurals::class.java)
        Strings.lookup = { id, count ->
            val name = names[id]
            if (count == null) texts.single[name] else texts.plural[name]?.get(if (count == 1) "one" else "other")
        }
    }

    private fun names(type: Class<*>) = type.fields.associate { it.getInt(null) to it.name }

    private fun elements(parent: Element, tag: String): List<Element> {
        val nodes = parent.getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun unescape(text: String) =
        text.replace(Regex("""\\(.)""")) { if (it.groupValues[1] == "n") "\n" else it.groupValues[1] }
}
