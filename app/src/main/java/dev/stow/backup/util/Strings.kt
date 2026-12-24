package dev.stow.backup.util

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.core.text.BidiFormatter
import dev.stow.backup.R
import java.util.Locale

/** The app's text in the chosen language, for the screens as well as the backup engine and notifications. */
object Strings {
    /** Offered in Settings. Each needs a values folder and a line in locales_config.xml. */
    val LANGUAGES = listOf(
        "en" to "English",
        "zh" to "简体中文",
        "hi" to "हिन्दी",
        "es" to "Español",
        "ar" to "العربية",
        "fr" to "Français",
        "bn" to "বাংলা",
        "pt" to "Português (Brasil)",
        "ru" to "Русский",
        "id" to "Bahasa Indonesia",
        "ur" to "اردو",
        "de" to "Deutsch",
        "ja" to "日本語",
        "mr" to "मराठी",
        "vi" to "Tiếng Việt",
        "it" to "Italiano"
    )

    private val RIGHT_TO_LEFT = setOf("ar", "ur")
    private const val PREFS = "stow_language"
    private const val KEY = "tag"

    @Volatile
    private var app: Context? = null

    @Volatile
    private var localized: Context? = null

    /** Finds a text, or its plural form for a count. Replaced in tests, which have no Android resources. */
    internal var lookup: (id: Int, count: Int?) -> String? = { id, count ->
        localized?.let { if (count == null) it.getString(id) else it.resources.getQuantityText(id, count).toString() }
    }

    fun init(context: Context) {
        app = context.applicationContext ?: context
        refresh()
    }

    /** Call when the phone's own language may have changed. */
    fun refresh() {
        localized = app?.let(::wrap)
    }

    /**
     * The language of the text actually shown, which is English when the phone's language has no translation.
     * Always uses 0-9, so sizes, counts, dates and PINs match each other in every language.
     */
    val locale: Locale
        get() = localized?.let { Locale.forLanguageTag(it.getString(R.string.language_tag) + "-u-nu-latn") }
            ?: Locale.getDefault()

    /** The language picked in Settings, or null to follow the phone. */
    fun chosen(context: Context): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales
            val first = if (locales == null || locales.isEmpty) return null else locales[0]
            return LANGUAGES.map { it.first }.firstOrNull { Locale.forLanguageTag(it).language == first.language }
        }
        return prefs(context).getString(KEY, null)
    }

    /** Saves the choice. From Android 13 the system restarts the screen; before that the caller must. */
    fun choose(context: Context, tag: String?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java)?.applicationLocales =
                if (tag == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
        } else {
            prefs(context).edit().putString(KEY, tag).commit()
            refresh()
        }
    }

    /** Applies the choice on Android 8-12, which have no per-app language of their own. */
    fun wrap(context: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return context
        val tag = prefs(context).getString(KEY, null) ?: return context
        val config = Configuration(context.resources.configuration)
        config.setLocales(LocaleList(Locale.forLanguageTag(tag)))
        return context.createConfigurationContext(config)
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Keeps sizes and codes such as "5.2 GB" in reading order on a right-to-left screen. */
    fun leftToRight(text: String): String =
        if (locale.language in RIGHT_TO_LEFT) "\u2066$text\u2069" else text

    internal fun text(@StringRes id: Int, args: Array<out Any>): String {
        val pattern = lookup(id, null) ?: return "text #$id"
        return format(pattern, args)
    }

    internal fun plural(@PluralsRes id: Int, count: Int, args: Array<out Any>): String {
        val pattern = lookup(id, count) ?: return "text #$id"
        return format(pattern, args)
    }

    private fun format(pattern: String, args: Array<out Any>): String {
        if (args.isEmpty()) return pattern
        // Keeps names, paths and sizes readable inside right-to-left sentences.
        if (locale.language !in RIGHT_TO_LEFT) return String.format(locale, pattern, *args)
        val bidi = BidiFormatter.getInstance(locale)
        val shown = args.map { if (it is String) bidi.unicodeWrap(it) else it }.toTypedArray()
        return String.format(locale, pattern, *shown)
    }
}

fun tr(@StringRes id: Int, vararg args: Any): String = Strings.text(id, args)

fun trn(@PluralsRes id: Int, count: Int, vararg args: Any): String = Strings.plural(id, count, args)

fun files(count: Int): String = trn(R.plurals.files, count, Formatters.count(count))

fun items(count: Int): String = trn(R.plurals.items, count, Formatters.count(count))

/** What went wrong, in words, even when the system gave no message. */
val Throwable.reason: String
    get() = message?.takeIf { it.isNotBlank() } ?: tr(R.string.err_unknown)

