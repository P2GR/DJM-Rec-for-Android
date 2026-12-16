package com.audiopro.djmrec

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources

/**
 * Status and error messages stay English in the models, so logs, Crashlytics, Analytics and tests
 * read the same everywhere; screens and the notification show them through here. A message that
 * matches the English text of one of [ids] is rebuilt from that string in the app language, with its
 * arguments moved across. Composed messages ("Mixer audio stopped: %1$s") translate their parts too.
 *
 * shortcut: a message whose English changes in code without its template here shows in English;
 * pass string ids through the models instead if that starts to drift.
 */
object MessageTranslator {
    internal val ids = intArrayOf(
        R.string.health_waiting, R.string.health_stream_closed, R.string.health_writer_failed,
        R.string.health_low_storage, R.string.health_usb_stopped, R.string.health_usb_packet_loss,
        R.string.health_overrun, R.string.health_overheating, R.string.health_silence, R.string.health_recording,
        R.string.health_signal_ready, R.string.health_low_battery, R.string.health_saved, R.string.health_marker_failed,
        R.string.live_platform_custom, R.string.live_platform_local,
        R.string.live_error_no_browser, R.string.live_error_no_share_app, R.string.live_camera_denied,
        R.string.live_msg_ready, R.string.live_msg_no_destination, R.string.live_msg_key_spaces,
        R.string.live_msg_key_required, R.string.live_msg_extra_max, R.string.live_msg_extra,
        R.string.live_msg_extra_spaces, R.string.live_msg_extra_key, R.string.live_msg_url_scheme,
        R.string.live_msg_url_invalid, R.string.live_msg_srt_port, R.string.live_msg_extra_reconnecting,
        R.string.live_msg_extra_stopped, R.string.live_msg_extra_key_refused, R.string.live_msg_video_stopped,
        R.string.live_msg_invalid_settings, R.string.live_msg_choose_camera, R.string.live_msg_preparing,
        R.string.live_msg_setup_failed, R.string.live_msg_choose_artwork, R.string.live_msg_unsupported_rate,
        R.string.live_msg_no_storage, R.string.live_msg_encoder_failed, R.string.live_msg_aac_failed,
        R.string.live_msg_artwork_failed, R.string.live_msg_camera_prep_failed, R.string.live_msg_preparation_failed,
        R.string.live_msg_video_start_failed, R.string.live_msg_recording_video, R.string.live_msg_connecting,
        R.string.live_msg_no_video_storage, R.string.live_msg_start_failed, R.string.live_msg_video_not_started,
        R.string.live_msg_storage_full, R.string.live_msg_storage_left, R.string.live_msg_validating,
        R.string.live_msg_reconnecting, R.string.live_msg_connection_failed, R.string.live_msg_streaming,
        R.string.live_msg_waiting_pcm, R.string.live_msg_waiting_aac, R.string.live_msg_waiting_camera,
        R.string.live_msg_waiting_h264, R.string.live_msg_disconnected, R.string.live_msg_key_rejected,
        R.string.live_msg_camera_failed, R.string.live_msg_camera_disconnected, R.string.live_msg_no_pcm,
        R.string.live_msg_no_aac, R.string.live_msg_camera_closed, R.string.live_msg_no_h264,
        R.string.live_msg_validation_timeout, R.string.live_msg_pcm_stalled, R.string.live_msg_aac_stalled,
        R.string.live_msg_h264_stalled, R.string.live_msg_artwork_unreadable, R.string.live_msg_artwork_render,
        R.string.live_msg_audio_unavailable, R.string.live_msg_pcm_stopped, R.string.live_msg_pcm_failed,
        R.string.live_msg_segment_create, R.string.live_msg_segment_muxer, R.string.live_msg_segment_start,
        R.string.live_msg_segment_write, R.string.live_msg_arming, R.string.live_msg_connect_mixer,
        R.string.live_msg_mixer_not_ready, R.string.live_msg_starting, R.string.live_msg_wait_signal,
        R.string.live_msg_camera_permission, R.string.live_msg_camera_blocked, R.string.live_msg_mixer_stopped,
        R.string.live_msg_finishing_video, R.string.live_msg_video_joined, R.string.live_msg_video_joined_files,
        R.string.live_msg_video_join_no_storage, R.string.live_msg_video_join_failed,
        R.string.youtube_kept_ready, R.string.youtube_dropped, R.string.youtube_creating, R.string.youtube_planned,
        R.string.youtube_ready, R.string.youtube_setup_failed, R.string.youtube_connecting,
        R.string.youtube_rtmp_timeout, R.string.youtube_starting, R.string.youtube_live,
        R.string.youtube_start_failed, R.string.youtube_finishing, R.string.youtube_finished,
        R.string.youtube_removed, R.string.youtube_finalize_failed, R.string.youtube_title_required,
        R.string.youtube_ingest_timeout, R.string.youtube_live_timeout, R.string.youtube_stream_gone,
        R.string.youtube_broadcast_gone, R.string.youtube_feed_rejected, R.string.youtube_feed_rejected_details,
        R.string.editor_read_failed, R.string.editor_unsupported_file, R.string.editor_export_failed,
        R.string.error_write, R.string.editor_no_audio, R.string.editor_track_failed, R.string.editor_create_failed,
        R.string.editor_encoder_failed, R.string.editor_storage_failed, R.string.editor_finalize_failed,
        R.string.editor_publish_failed,
        R.string.recording_error_service_blocked, R.string.recording_error_start_blocked,
        R.string.recording_error_usb_stopped, R.string.recording_error_exclusive, R.string.recording_error_usb_params,
        R.string.recording_error_usb_iso, R.string.recording_error_storage_tracks, R.string.recording_error_storage,
        R.string.recording_error_create, R.string.recording_error_journal, R.string.recording_error_encoder,
        R.string.recording_error_checkpoint, R.string.recording_error_recovery_checkpoint,
        R.string.recording_error_next_part, R.string.recording_error_continue_wav,
        R.string.recording_error_journal_part, R.string.recording_error_publish_part,
        R.string.recording_error_publication, R.string.recording_error_live_continues,
        R.string.recording_error_disconnected_saved, R.string.recording_error_disconnected,
        R.string.recording_error_input_timeout, R.string.recording_error_input_unavailable,
        R.string.recording_error_pair, R.string.recording_error_advanced, R.string.recording_error_open_input,
        R.string.recording_error_no_port_input,
        R.string.multitrack_title_master, R.string.multitrack_mono_input, R.string.multitrack_stereo_input,
        R.string.multitrack_route_unreadable, R.string.multitrack_route_unconfirmed, R.string.multitrack_route_failed,
        R.string.library_name_empty, R.string.library_name_too_long, R.string.library_name_characters,
        R.string.library_name_format
    )

    @Volatile private var templates: MessageTemplates? = null

    /** [message] in [context]'s language; text that is no known message comes back unchanged. */
    fun translate(context: Context, message: String): String {
        val english = templates ?: AppLanguage.english(context).resources
            .let { resources -> MessageTemplates(ids.map(resources::getString)) }.also { templates = it }
        return english.translate(message) { index, args -> context.getString(ids[index], *args) }
    }
}

/** [message], an English model message, in the app language. */
@Composable
fun translated(message: String): String {
    val context = LocalContext.current
    val resources = LocalResources.current
    return remember(message, resources) { MessageTranslator.translate(context, message) }
}

/** English string templates ("Camera failed: %1$s") matched against finished messages. */
internal class MessageTemplates(english: List<String>) {
    private class Template(val index: Int, val regex: Regex, val slots: List<Slot>, val literal: Int)
    /** Where a captured argument goes, and whether it is a %d number or %s text. */
    private class Slot(val position: Int, val number: Boolean)

    // Most literal text first, so a specific template wins over a looser one that also matches.
    private val templates = english.mapIndexed(::compile).sortedByDescending { it.literal }

    /** [message] rebuilt by [format] (template index, arguments), or [message] when nothing matches. */
    fun translate(message: String, format: (Int, Array<Any>) -> String): String {
        for (template in templates) {
            val match = template.regex.matchEntire(message) ?: continue
            val args = arrayOfNulls<Any>((template.slots.maxOfOrNull { it.position } ?: -1) + 1)
            template.slots.forEachIndexed { i, slot ->
                val value = match.groupValues[i + 1]
                // A text argument may itself be a message; it is always shorter, so this ends.
                args[slot.position] = if (slot.number) value.toBigInteger() else translate(value, format)
            }
            return format(template.index, args.requireNoNulls())
        }
        // The service ends a reason with a full stop before adding a sentence ("... remains. Livestream continues.").
        val bare = message.removeSuffix(".")
        return if (bare == message) message else translate(bare, format).let { if (it == bare) message else "$it." }
    }

    private fun compile(index: Int, text: String): Template {
        val slots = mutableListOf<Slot>()
        val pattern = StringBuilder()
        var end = 0
        for (placeholder in PLACEHOLDER.findAll(text)) {
            pattern.append(Regex.escape(text.substring(end, placeholder.range.first)))
            if (placeholder.value == "%%") pattern.append('%') else {
                val number = placeholder.groupValues[2] == "d"
                slots += Slot(placeholder.groupValues[1].toIntOrNull()?.minus(1) ?: slots.size, number)
                pattern.append(if (number) "(-?\\d+)" else "(.*?)")
            }
            end = placeholder.range.last + 1
        }
        pattern.append(Regex.escape(text.substring(end)))
        val literal = text.replace(PLACEHOLDER, "").length
        require(literal > 0) { "Template without text: $text" }
        return Template(index, Regex(pattern.toString(), RegexOption.DOT_MATCHES_ALL), slots, literal)
    }

    private companion object {
        val PLACEHOLDER = Regex("""%(?:(\d+)\$)?([sd])|%%""")
    }
}
