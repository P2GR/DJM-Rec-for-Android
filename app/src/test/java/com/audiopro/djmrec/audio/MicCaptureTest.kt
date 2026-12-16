package com.audiopro.djmrec.audio

import android.media.AudioDeviceInfo
import android.media.MediaRecorder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MicCaptureTest {
    @Test
    fun `unprocessed comes first only where the phone supports it`() {
        assertEquals(
            listOf(MediaRecorder.AudioSource.UNPROCESSED, MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.CAMCORDER),
            micSources(unprocessedSupported = true)
        )
        assertEquals(
            listOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.CAMCORDER),
            micSources(unprocessedSupported = false)
        )
    }

    @Test
    fun `the set's rate first, then 48 kHz`() {
        assertEquals(listOf(96_000, 48_000), micRates(96_000))
        assertEquals(listOf(44_100, 48_000), micRates(44_100))
        assertEquals(listOf(48_000), micRates(48_000))
        assertEquals(listOf(48_000), micRates(0))
    }

    @Test
    fun `the first built-in mic is chosen, never a headset or usb input`() {
        val types = listOf(AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_BUILTIN_MIC, AudioDeviceInfo.TYPE_BUILTIN_MIC)
        assertEquals(2, builtInMicIndex(types))
        assertEquals(-1, builtInMicIndex(listOf(AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_TELEPHONY)))
    }

    @Test
    fun `meter reads peak and rms once per 100 ms`() {
        val meter = MicMeter(sampleRate = 1_000)
        val half = ShortArray(50) { if (it % 2 == 0) 16_384 else -16_384 }
        assertNull(meter.add(half, half.size))
        val (peak, rms) = meter.add(half, half.size)!!
        assertEquals(-6.02f, peak, 0.01f)
        assertEquals(-6.02f, rms, 0.01f)
        val silence = ShortArray(100)
        assertEquals(-60f to -60f, meter.add(silence, silence.size))
    }
}
