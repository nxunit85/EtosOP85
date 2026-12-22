package com.worktools.emptylog

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class I18nTest {
    @After
    fun reset() = I18n.use(Lang.EN)

    private val placeholder = Regex("\\{\\d}")
    private fun holes(s: String) = placeholder.findAll(s).map { it.value }.toSortedSet()

    @Test
    fun polishAndDutchHaveTheSameTexts() {
        assertEquals(PL_STRINGS.keys, NL_STRINGS.keys)
    }

    @Test
    fun placeholdersMatchEnglish() {
        for ((name, table) in listOf("PL" to PL_STRINGS, "NL" to NL_STRINGS)) {
            for ((en, tr) in table) {
                assertEquals("$name: $en", holes(en), holes(tr))
                assertTrue("$name empty: $en", tr.isNotBlank() || en.isBlank())
            }
        }
    }

    @Test
    fun switchesLanguage() {
        assertEquals("Start shift", t("Start shift"))
        I18n.use(Lang.PL)
        assertEquals("Start zmiany", t("Start shift"))
        assertEquals("Zmiana od 06:30", t("Shift since {0}", "06:30"))
        I18n.use(Lang.NL)
        assertEquals("Dienst sinds 06:30", t("Shift since {0}", "06:30"))
        assertEquals("Colli picken", Position.CASE.label)
        // Unknown text falls back to English.
        assertEquals("Something new", t("Something new"))
    }
}
