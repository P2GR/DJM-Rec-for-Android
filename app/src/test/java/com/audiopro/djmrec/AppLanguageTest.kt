package com.audiopro.djmrec

import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.w3c.dom.Element

class AppLanguageTest {
    @Test
    fun `stored tags map to locales and back`() {
        assertNull(AppLanguage.localeFor(null))
        assertNull(AppLanguage.localeFor(""))
        assertNull(AppLanguage.localeFor("fi"), "a tag the app does not ship follows the device")
        assertEquals(Locale("zh", "TW"), AppLanguage.localeFor("zh-TW"))
        assertEquals(Locale("pt", "BR"), AppLanguage.localeFor("pt-BR"))
        AppLanguage.options.keys.forEach { assertEquals(it, AppLanguage.tagFor(AppLanguage.localeFor(it))) }
    }

    @Test
    fun `system locales map to the closest option`() {
        assertEquals("", AppLanguage.tagFor(null))
        assertEquals("", AppLanguage.tagFor(Locale.forLanguageTag("fi-FI")))
        assertEquals("en", AppLanguage.tagFor(Locale.forLanguageTag("en-GB")))
        assertEquals("pt-BR", AppLanguage.tagFor(Locale.forLanguageTag("pt-PT")))
        assertEquals("zh-TW", AppLanguage.tagFor(Locale.forLanguageTag("zh-Hant-TW")))
        assertEquals("zh-CN", AppLanguage.tagFor(Locale.forLanguageTag("zh-Hans-CN")))
    }

    @Test
    fun `locales_config xml lists exactly the offered languages`() {
        val file = listOf("src/main/res/xml/locales_config.xml", "app/src/main/res/xml/locales_config.xml")
            .map(::File).first { it.exists() }
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("locale")
        val tags = List(nodes.length) { (nodes.item(it) as Element).getAttribute("android:name") }
        assertEquals(AppLanguage.options.keys.toList(), tags)
    }
}
