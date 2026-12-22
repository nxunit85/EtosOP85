package com.worktools.emptylog

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** The app's languages. [locale] is used for dates (weekday and month names). */
enum class Lang(val code: String, val locale: Locale) {
    EN("en", Locale.UK),
    PL("pl", Locale("pl", "PL")),
    NL("nl", Locale("nl", "NL")),
}

object I18n {
    /** Current language. Compose state, so every screen updates the moment it changes. */
    var lang by mutableStateOf(Lang.EN)
        private set

    private var loaded = false

    /** Loads the saved choice; on first start the phone's language decides (Polish, Dutch, else English). */
    fun init(ctx: Context) {
        if (loaded) return
        val saved = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("lang", null)
        val code = saved ?: Locale.getDefault().language
        lang = Lang.values().firstOrNull { it.code == code } ?: Lang.EN
        loaded = true
    }

    fun set(ctx: Context, l: Lang) {
        lang = l
        loaded = true
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putString("lang", l.code).apply()
    }

    /** For tests and previews. */
    fun use(l: Lang) {
        lang = l
        loaded = true
    }
}

/**
 * Translates an English text. Placeholders {0}, {1}, … are filled with [args].
 * Missing translations fall back to English.
 */
fun t(en: String, vararg args: Any?): String {
    val table = when (I18n.lang) {
        Lang.EN -> null
        Lang.PL -> PL_STRINGS
        Lang.NL -> NL_STRINGS
    }
    var s = table?.get(en) ?: en
    args.forEachIndexed { i, a -> s = s.replace("{$i}", a.toString()) }
    return s
}
