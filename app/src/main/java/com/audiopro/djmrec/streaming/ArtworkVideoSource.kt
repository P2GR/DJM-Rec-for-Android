package com.audiopro.djmrec.streaming

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.graphics.SurfaceTexture
import android.view.Surface
import com.pedro.encoder.input.sources.OrientationConfig
import com.pedro.encoder.input.sources.video.VideoSource
import kotlin.math.min

/** User-selected still image source used when DJ only wants to broadcast mixer audio. */
class ArtworkVideoSource(
    private val context: Context,
    artworkUri: String,
    private val onFailure: (String) -> Unit
) : VideoSource() {
    private val artworkUri = Uri.parse(artworkUri)
    @Volatile
    private var running = false
    private var worker: Thread? = null
    private var surface: Surface? = null
    private var artwork: Bitmap? = null
    private var portrait = false

    override fun create(width: Int, height: Int, fps: Int, rotation: Int): Boolean {
        portrait = rotation == 90 || rotation == 270
        artwork = runCatching { if (portrait) decodeArtwork(height, width) else decodeArtwork(width, height) }.getOrNull()
        return artwork != null
    }

    /** The artwork is drawn upright, so it must not get the turn RootEncoder gives a camera picture. */
    override fun getOrientationConfig() = OrientationConfig(cameraOrientation = 0, isPortrait = portrait)

    override fun start(surfaceTexture: SurfaceTexture) {
        if (running) return
        this.surfaceTexture = surfaceTexture
        val picture = artwork
        if (picture == null) {
            onFailure(ARTWORK_UNUSABLE)
            return
        }
        surfaceTexture.setDefaultBufferSize(picture.width, picture.height)
        surface = Surface(surfaceTexture)
        running = true
        worker = Thread({
            val frameDelay = (1_000L / fps.coerceAtLeast(1)).coerceAtLeast(1)
            var consecutiveFailures = 0
            while (running) {
                val target = surface
                val frame = artwork
                var canvas: Canvas? = null
                try {
                    canvas = target?.lockCanvas(null)
                    if (canvas != null && frame != null) canvas.drawBitmap(frame, 0f, 0f, null)
                    consecutiveFailures = 0
                } catch (_: Exception) {
                    consecutiveFailures++
                } finally {
                    if (canvas != null) runCatching { target?.unlockCanvasAndPost(canvas) }
                }
                if (consecutiveFailures >= 3) {
                    running = false
                    onFailure("Phone could not render livestream artwork")
                    break
                }
                try {
                    Thread.sleep(frameDelay)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
        }, "DjmLiveArtwork").apply { start() }
    }

    override fun stop() {
        running = false
        worker?.interrupt()
        runCatching { worker?.join(1_000) }
        worker = null
        surface?.release()
        surface = null
    }

    override fun release() {
        stop()
        artwork?.recycle()
        artwork = null
    }

    override fun isRunning(): Boolean = running

    /** The artwork as viewers see it: whole, centred on black in a [width] x [height] frame. */
    private fun decodeArtwork(width: Int, height: Int): Bitmap {
        require(artworkUri != Uri.EMPTY) { "Artwork URI is missing" }
        val source = ImageDecoder.createSource(context.contentResolver, artworkUri)
        val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longestSide = maxOf(info.size.width, info.size.height)
            val targetLongestSide = maxOf(width, height) * 2
            decoder.setTargetSampleSize((longestSide / targetLongestSide).coerceAtLeast(1))
        }
        return centredOnBlack(decoded, decoded.width, decoded.height, width, height).also { decoded.recycle() }
    }
}

/** [picture], shown in its [ownWidth] x [ownHeight] shape, whole and centred on black in a [width] x [height] frame. */
internal fun centredOnBlack(picture: Bitmap, ownWidth: Int, ownHeight: Int, width: Int, height: Int): Bitmap {
    val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(output)
    canvas.drawColor(Color.BLACK)
    val scale = min(width.toFloat() / ownWidth, height.toFloat() / ownHeight)
    val drawnWidth = ownWidth * scale
    val drawnHeight = ownHeight * scale
    val destination = RectF(
        (width - drawnWidth) / 2f,
        (height - drawnHeight) / 2f,
        (width + drawnWidth) / 2f,
        (height + drawnHeight) / 2f
    )
    canvas.drawBitmap(picture, null, destination, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    return output
}
