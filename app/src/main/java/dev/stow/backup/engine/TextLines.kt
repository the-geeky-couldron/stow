package dev.stow.backup.engine

import java.io.Reader

/** What vCard and iCalendar files have in common: long lines, parameters and escaped text. */
internal data class TextLine(val name: String, val params: Map<String, List<String>>, val value: String) {
    fun param(key: String): String? = params[key]?.firstOrNull()
    fun hasType(type: String): Boolean = params["TYPE"].orEmpty().any { it.equals(type, ignoreCase = true) }
}

internal object TextLines {
    /** Joins folded lines (a line starting with a space continues the previous one) and parses each. */
    fun read(reader: Reader): Sequence<TextLine> = sequence {
        var current: StringBuilder? = null
        for (raw in reader.buffered().lineSequence()) {
            val line = raw.trimEnd('\r')
            if (line.startsWith(' ') || line.startsWith('\t')) {
                current?.append(line, 1, line.length)
                continue
            }
            current?.let { parse(it.toString())?.let { parsed -> yield(parsed) } }
            current = StringBuilder(line)
        }
        current?.let { parse(it.toString())?.let { parsed -> yield(parsed) } }
    }

    private fun parse(line: String): TextLine? {
        var quoted = false
        var colon = -1
        val cuts = mutableListOf<Int>()
        for ((i, c) in line.withIndex()) {
            when {
                c == '"' -> quoted = !quoted
                c == ';' && !quoted -> cuts += i
                c == ':' && !quoted -> colon = i
            }
            if (colon >= 0) break
        }
        if (colon < 0) return null
        val bounds = listOf(-1) + cuts + colon
        val parts = bounds.zipWithNext { a, b -> line.substring(a + 1, b) }
        val params = mutableMapOf<String, List<String>>()
        for (part in parts.drop(1)) {
            // "TEL;HOME:" is an old way to write "TEL;TYPE=HOME:".
            val key = if ('=' in part) part.substringBefore('=').trim().uppercase() else "TYPE"
            val value = part.substringAfter('=').trim()
            val values = if (value.startsWith('"')) listOf(value.trim('"')) else value.split(',')
            params[key] = params[key].orEmpty() + values
        }
        // "item1.TEL" groups lines together; the group doesn't matter here.
        return TextLine(parts[0].substringAfterLast('.').trim().uppercase(), params, line.substring(colon + 1))
    }

    fun escape(text: String): String = text
        .replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,")
        .replace("\r\n", "\n").replace('\r', '\n').replace("\n", "\\n")

    fun unescape(text: String): String = split(text, null).first()

    /** Splits at [separator] unless it is escaped, and unescapes every part. */
    fun split(text: String, separator: Char?): List<String> {
        val parts = mutableListOf<String>()
        val part = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\\' && i + 1 < text.length) {
                val next = text[++i]
                part.append(if (next == 'n' || next == 'N') '\n' else next)
            } else if (c == separator) {
                parts += part.toString()
                part.clear()
            } else {
                part.append(c)
            }
            i++
        }
        parts += part.toString()
        return parts
    }

    /** Free text that is safe inside a quoted parameter. */
    fun paramText(text: String): String = text.filterNot { it in "\":;,\\" || it.isISOControl() }.trim()
}
