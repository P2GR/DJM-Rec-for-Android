package com.audiopro.djmrec

import com.audiopro.djmrec.audio.RecordingHealth
import com.audiopro.djmrec.audio.RecordingHealthEvaluator
import com.audiopro.djmrec.audio.RecordingHealthInput
import com.audiopro.djmrec.storage.RecordingNamePolicy
import com.audiopro.djmrec.streaming.LivePlatform
import com.audiopro.djmrec.streaming.LiveStreamConfig
import com.audiopro.djmrec.streaming.LiveStreamState
import com.audiopro.djmrec.streaming.LiveVideoMode
import com.audiopro.djmrec.streaming.MediaProgressWatchdog
import com.audiopro.djmrec.streaming.mediaValidationFailure
import com.audiopro.djmrec.streaming.smallerVideo
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail
import org.w3c.dom.Element

/**
 * Gate for translations: every values-xx/strings.xml carries exactly the English translatable
 * strings and plurals, with the same format placeholders, and nothing aapt would mangle.
 */
class TranslationsTest {
    private val res = listOf("src/main/res", "app/src/main/res").map(::File).first { it.isDirectory }
    private val english by lazy { parse(File(res, "values/strings.xml")) }
    private val translations by lazy {
        res.listFiles { dir -> dir.name.startsWith("values-") }.orEmpty()
            .map { File(it, "strings.xml") }.filter { it.exists() }.sorted()
    }

    private class Resources(val strings: Map<String, String>, val plurals: Map<String, Map<String, String>>) {
        val all get() = strings + plurals.flatMap { (name, items) -> items.map { (quantity, text) -> "$name/$quantity" to text } }
    }

    private fun parse(file: File): Resources {
        val root = runCatching { DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement }
            .getOrElse { fail("${file.path} is not valid XML (escape & as &amp; and < as &lt;): ${it.message}") }
        fun Element.children(tag: String) = getElementsByTagName(tag).let { nodes -> List(nodes.length) { nodes.item(it) as Element } }
        val translatable = { element: Element -> element.getAttribute("translatable") != "false" }
        return Resources(
            root.children("string").filter(translatable).associate { it.getAttribute("name") to it.textContent },
            root.children("plurals").filter(translatable).associate { plural ->
                plural.getAttribute("name") to plural.children("item").associate { it.getAttribute("quantity") to it.textContent }
            }
        )
    }

    private val placeholder = Regex("""%(\d+\$)?[-#+ 0,(]*\d*(\.\d+)?[a-zA-Z%]""")
    private fun placeholders(text: String) = placeholder.findAll(text).map { it.value }.sorted().toList()

    private fun checkText(file: File, name: String, text: String) {
        val quoted = text.length >= 2 && text.startsWith("\"") && text.endsWith("\"")
        if (!quoted) {
            assertTrue(Regex("""(?<!\\)['"]""").find(text) == null,
                "${file.path} $name: escape ' as \\' and \" as \\\" in: $text")
        }
        val arguments = placeholders(text).filter { it != "%%" && it != "%n" }
        assertTrue(arguments.size < 2 || arguments.all { '$' in it },
            "${file.path} $name: use positional placeholders like %1\$s when there are several: $text")
    }

    @Test
    fun `english strings are well formed`() {
        val file = File(res, "values/strings.xml")
        english.all.forEach { (name, text) -> checkText(file, name, text) }
    }

    @Test
    fun `every translation has exactly the english keys, placeholders and escaping`() {
        translations.forEach { file ->
            val language = file.parentFile.name.removePrefix("values-").replace("-r", "-")
            assertTrue(language in AppLanguage.options && language != "en",
                "${file.path}: values-$language is not a language in AppLanguage.options / locales_config.xml")
            val translated = parse(file)
            assertEquals(english.strings.keys - translated.strings.keys, emptySet(), "${file.path}: missing strings")
            assertEquals(translated.strings.keys - english.strings.keys, emptySet(), "${file.path}: strings English does not have")
            assertEquals(english.plurals.keys, translated.plurals.keys, "${file.path}: plurals differ")
            translated.strings.forEach { (name, text) ->
                assertEquals(placeholders(english.strings.getValue(name)), placeholders(text), "${file.path} $name: placeholders")
            }
            translated.plurals.forEach { (name, items) ->
                assertTrue("other" in items, "${file.path} $name: needs an \"other\" item")
                items.forEach { (quantity, text) ->
                    assertEquals(placeholders(english.plurals.getValue(name).getValue("other")), placeholders(text),
                        "${file.path} $name/$quantity: placeholders")
                }
            }
            translated.all.forEach { (name, text) -> checkText(file, name, text) }
        }
    }

    private val names by lazy { R.string::class.java.fields.associate { it.getInt(null) to it.name } }
    private val templates by lazy {
        MessageTemplates(MessageTranslator.ids.map { english.strings.getValue(names.getValue(it)).replace("\\'", "'") })
    }

    /** Names the template that matched and its arguments, so nested messages show. */
    private fun translate(message: String) = templates.translate(message) { index, args ->
        "<" + (listOf(names.getValue(MessageTranslator.ids[index])) + args).joinToString("|") + ">"
    }

    @Test
    fun `model messages translate with their arguments and the messages inside them`() {
        assertEquals("<live_msg_extra|2|<live_msg_extra_key>>",
            translate("Extra destination 2: add the stream key, such as rtmp://live.twitch.tv/app/YOUR-KEY"))
        assertEquals("<live_msg_extra|1|<live_msg_unreachable>>",
            translate("Extra destination 1: Could not reach the server. Check the server address and your internet connection."))
        assertEquals("<live_msg_mixer_stopped|<recording_error_disconnected_saved>>",
            translate("The stream ended: USB mixer disconnected. Recording finalized safely."))
        assertEquals("<recording_error_live_continues|<health_low_storage>.>",
            translate("Less than one minute of storage remains. Livestream continues."))
        assertEquals("<health_low_battery|15>", translate("Battery 15% and not charging: connect power"))
        assertEquals("<live_msg_camera_failed|vendor detail>", translate("Camera failed: vendor detail"))
        assertEquals("Not a known message", translate("Not a known message"))
    }

    @Test
    fun `messages the models build all have a template`() {
        fun config(server: String = "rtmp://example.com/live", key: String = "k", extras: List<String> = emptyList(),
                   platform: LivePlatform = LivePlatform.CUSTOM) =
            LiveStreamConfig(platform, server, key, LiveVideoMode.ARTWORK, portrait = false, extraDestinations = extras)
        val settings = listOf(config(platform = LivePlatform.LOCAL), config(key = "a b"), config(key = ""),
            config(server = "https://example.com/live"), config(server = "rtmp://"), config(server = "srt://example.com"),
            config(extras = List(4) { "rtmp://a.example/app/k" }), config(extras = listOf("rtmp://live.twitch.tv/app")),
            config(extras = listOf("https://a.example/app/k")))
        val stages = listOf(LiveStreamState(), LiveStreamState(audioPcmBytes = 1),
            LiveStreamState(videoMode = LiveVideoMode.BACK_CAMERA, audioPcmBytes = 1, audioFramesSent = 1),
            LiveStreamState(audioPcmBytes = 1, audioFramesSent = 1),
            LiveStreamState(audioPcmBytes = 1, audioFramesSent = 1, videoFramesSent = 1))
        fun stall(pcm: Long, audio: Long, video: Long) = MediaProgressWatchdog().apply { reset(0) }.failure(25_000, pcm, audio, video)!!
        val badNames = listOf("" to "wav", "a".repeat(101) to "wav", "a/b" to "wav", "set" to "ogg")
        val messages = settings.map { runCatching { it.endpoint(); it.extraEndpoints() }.exceptionOrNull()!!.message!! } +
            stages.map(::mediaValidationFailure) + listOf(stall(0, 0, 0), stall(1, 0, 1), stall(1, 1, 0)) +
            badNames.map { (name, extension) -> runCatching { RecordingNamePolicy.displayName(name, extension) }.exceptionOrNull()!!.message!! } +
            smallerVideo(1440, 1080) + LiveStreamState().message + LivePlatform.entries.map { it.label }.filter { it !in setOf("YouTube", "Twitch", "Mixcloud") }
        messages.forEach { assertTrue(translate(it).startsWith("<"), "no template in MessageTranslator.ids for: $it") }
    }

    @Test
    fun `health texts in strings xml match the English messages diagnostics report`() {
        val healthy = RecordingHealthInput(recording = true, usbIso = true, streamOpen = true, freeBytes = 1L shl 30,
            remainingSeconds = 3600, packetDelta = 100, byteDelta = 1000, nonZeroByteDelta = 500, missedPacketDelta = 0,
            resubmitFailures = 0, xRuns = 0, writerErrorCode = 0)
        val inputs = listOf(healthy, healthy.copy(recording = false), healthy.copy(streamOpen = false),
            healthy.copy(writerErrorCode = 7), healthy.copy(freeBytes = 1), healthy.copy(packetDelta = 0),
            healthy.copy(missedPacketDelta = 1), healthy.copy(xRuns = 1), healthy.copy(thermalStatus = 3),
            healthy.copy(batteryPercent = 10, charging = false), healthy.copy(nonZeroByteDelta = 0))
        (inputs.map(RecordingHealthEvaluator::evaluate) + RecordingHealth.Ready).forEach { health ->
            val text = english.strings.getValue(names.getValue(health.textRes)).replace("\\'", "'")
            assertEquals(health.message, String.format(Locale.ROOT, text, health.textArg))
        }
    }
}
