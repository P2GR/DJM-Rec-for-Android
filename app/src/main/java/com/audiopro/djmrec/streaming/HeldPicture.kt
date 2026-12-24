package com.audiopro.djmrec.streaming

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.media.ImageWriter
import android.util.Log
import android.view.Surface
import java.nio.ByteBuffer
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Longer than any one frame takes to draw. */
internal const val LAST_FRAME_MS = 150L

/** Sends the last picture of a camera that is away into its [texture] again and again. Used on [executor] only. */
internal class HeldPicture(
    private val texture: SurfaceTexture,
    private val picture: Bitmap,
    private val fps: Int,
    private val executor: ScheduledExecutorService
) {
    val portrait = picture.height > picture.width
    private val pixels = ByteBuffer.allocateDirect(picture.byteCount).also { picture.copyPixelsToBuffer(it) }
    /** Encoders drop a picture that is not later than the one before, and a camera can run on another clock than ours. */
    private val cameraClock = texture.timestamp - System.nanoTime()
    private var surface: Surface? = null
    private var writer: ImageWriter? = null
    private var sender: ScheduledFuture<*>? = null
    private var lastSent = 0L

    fun start() {
        if (sender != null) return
        texture.setDefaultBufferSize(picture.width, picture.height)
        surface = Surface(texture)
        writer = ImageWriter.newInstance(surface!!, 2, PixelFormat.RGBA_8888)
        // The camera's own pace: the encoder counts pictures to place its key frames.
        sender = executor.scheduleWithFixedDelay(::send, 0, 1_000L / fps.coerceAtLeast(1), TimeUnit.MILLISECONDS)
    }

    private fun send() {
        val target = writer ?: return
        runCatching {
            val image = target.dequeueInputImage()
            val plane = image.planes[0]
            val row = picture.width * 4
            pixels.clear()
            for (y in 0 until picture.height) {
                pixels.limit((y + 1) * row)
                pixels.position(y * row)
                plane.buffer.position(y * plane.rowStride)
                plane.buffer.put(pixels)
            }
            val time = System.nanoTime() + cameraClock
            image.timestamp = time
            target.queueInputImage(image)
            lastSent = time
        }.onFailure { Log.w("HeldPicture", "Picture not sent", it) }
    }

    /** Frees the texture for the camera. Pictures still waiting in it would be drawn at the turn of the camera. */
    fun stop() {
        if (sender == null) return
        sender?.cancel(false)
        sender = null
        val giveUp = System.nanoTime() + TimeUnit.SECONDS.toNanos(1)
        while (texture.timestamp < lastSent && System.nanoTime() < giveUp) Thread.sleep(5)
        Thread.sleep(LAST_FRAME_MS)
        writer?.close()
        writer = null
        surface?.release()
        surface = null
    }
}
