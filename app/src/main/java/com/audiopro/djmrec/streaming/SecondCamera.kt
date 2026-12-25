package com.audiopro.djmrec.streaming

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import com.pedro.encoder.input.gl.render.filters.BaseFilterRender
import com.pedro.encoder.input.video.CameraHelper.Facing
import com.pedro.encoder.utils.gl.GlUtil
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

private const val TAG = "SecondCamera"

/** Whether the phone can film with the first camera on either side at once: those are the ones the library picks. */
internal fun CameraManager.canFilmBothSides(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && runCatching {
    val both = listOf(firstOn(Facing.BACK), firstOn(Facing.FRONT))
    concurrentCameraIds.any { it.containsAll(both) }
}.getOrDefault(false)

private fun CameraManager.firstOn(side: Facing): String {
    val facing = if (side == Facing.FRONT) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
    return cameraIdList.first { getCameraCharacteristics(it)[CameraCharacteristics.LENS_FACING] == facing }
}

/**
 * The camera on the other side of the phone, as a small picture in the corner. Android wants both cameras open before
 * either of them films, and the library films as soon as its own is open. So: [open] this one, start the main one,
 * then [film]. Whenever this one fails, the main picture goes on alone. Used on [executor] only.
 */
internal class SecondCamera(context: Context, private val executor: Executor) {
    private val cameras = context.getSystemService(CameraManager::class.java)
    private val thread = HandlerThread("DjmSecondCamera").apply { start() }
    private val handler = Handler(thread.looper)
    private val texture = SurfaceTexture(false).apply { setDefaultBufferSize(1280, 720) }
    private val surface = Surface(texture)
    private var device: CameraDevice? = null
    private var refused = false
    /** The latest picture when it was last opened. */
    private var openedAt = -1L
    val picture = CornerPicture(texture)

    /** Another app or the heat keeps it away, so it is worth a new try: one that gave no picture since the last is not. */
    val ended: Boolean get() = !refused && device == null && texture.timestamp != openedAt

    @SuppressLint("MissingPermission") // the main camera needs it too, so it was asked
    fun open(side: Facing) {
        close()
        if (refused) return
        openedAt = texture.timestamp
        val answer = CompletableFuture<CameraDevice>()
        runCatching {
            cameras.openCamera(cameras.firstOn(side), object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (!answer.complete(camera)) camera.close() // we stopped waiting
                }

                override fun onDisconnected(camera: CameraDevice) = lost(camera, "taken by another app")

                override fun onError(camera: CameraDevice, error: Int) = lost(camera, "error $error")

                private fun lost(camera: CameraDevice, why: String) {
                    answer.completeExceptionally(IllegalStateException(why))
                    end(camera, why)
                }
            }, handler)
            device = answer.get(ANSWER_MS, TimeUnit.MILLISECONDS)
        }.onFailure {
            answer.cancel(false)
            Log.w(TAG, "Not opened: $it")
        }
    }

    fun film() {
        val camera = device ?: return
        runCatching {
            val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply { addTarget(surface) }.build()
            val session = object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    runCatching { session.setRepeatingRequest(request, null, handler) }.onFailure { end(camera, "$it") }
                }

                override fun onConfigureFailed(session: CameraCaptureSession) = end(camera, "not possible next to the main one")
            }
            camera.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                listOf(OutputConfiguration(surface)), { handler.post(it) }, session))
            picture.visible = true
        }.onFailure { end(camera, "$it") }
    }

    /** From any thread. */
    private fun end(camera: CameraDevice, why: String) {
        Log.w(TAG, "Ended: $why")
        camera.close()
        runCatching { executor.execute { if (device === camera) close() } } // refused once the app is closing
    }

    /** The main camera failed next to this one, so it goes on alone for good. False when this one was not open. */
    fun giveUp(): Boolean {
        if (device == null) return false
        refused = true
        close()
        return true
    }

    fun close() {
        picture.visible = false
        device?.close()
        device = null
    }

    /** Only after the library has stopped drawing. */
    fun release() {
        close()
        surface.release()
        texture.release()
        thread.quitSafely()
    }

    private companion object {
        const val ANSWER_MS = 5_000L
    }
}

/** Draws the frames in [second] over the main picture, on the library's drawing thread. */
internal class CornerPicture(private val second: SurfaceTexture) : BaseFilterRender() {
    @Volatile
    var visible = false
        set(value) {
            leftover = -1
            field = value
        }
    /** The last picture of the camera before, which is still in [second] at the first frame. */
    @Volatile
    private var leftover = -1L
    @Volatile
    var pose: PhonePose? = null
    /** Viewers get the whole picture flipped then, so text reads normally. */
    @Volatile
    var mainIsFront = false

    private val textureId = IntArray(1)
    private var program = 0
    private var aPosition = 0
    private var uTurn = 0
    private var uCorner = 0
    private var uEdge = 0

    init {
        squareVertex = ByteBuffer.allocateDirect(8 * FLOAT_SIZE_BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer()
        squareVertex.put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).position(0)
    }

    override fun initGlFilter(context: Context) {
        program = GlUtil.createProgram(VERTEX, FRAGMENT)
        aPosition = GLES20.glGetAttribLocation(program, "aPosition")
        uTurn = GLES20.glGetUniformLocation(program, "uTurn")
        uCorner = GLES20.glGetUniformLocation(program, "uCorner")
        uEdge = GLES20.glGetUniformLocation(program, "uEdge")
        GLES20.glUseProgram(program)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uMain"), 0)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uSecond"), 1)
        GLES20.glGenTextures(1, textureId, 0)
        second.attachToGLContext(textureId[0])
    }

    override fun drawFilter() {
        GLES20.glUseProgram(program)
        GLES20.glVertexAttribPointer(aPosition, 2, GLES20.GL_FLOAT, false, 0, squareVertex)
        GLES20.glEnableVertexAttribArray(aPosition)
        val held = pose?.takeIf { visible }
        if (held != null) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            second.updateTexImage()
            if (leftover < 0) leftover = second.timestamp
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId[0])
            second.getTransformMatrix(STMatrix)
            // Upright like the main picture, and always flipped: as small picture the front camera would come out as a
            // mirror, and the rear one shares the flip of the front one.
            Matrix.translateM(MVPMatrix, 0, STMatrix, 0, 0.5f, 0.5f, 0f)
            Matrix.rotateM(MVPMatrix, 0, held.phoneTurn.toFloat(), 0f, 0f, 1f)
            Matrix.scaleM(MVPMatrix, 0, -1f, 1f, 1f)
            Matrix.translateM(MVPMatrix, 0, -0.5f, -0.5f, 0f)
            GLES20.glUniformMatrix4fv(uTurn, 1, false, MVPMatrix, 0)
            GLES20.glUniform2f(uEdge, EDGE / if (held.portrait) 9 else 16, EDGE / if (held.portrait) 16 else 9)
        }
        // Nothing has come from the camera yet: outside the frame.
        val left = if (held == null || second.timestamp == leftover) 2f else if (mainIsFront) SIDE else 1f - SIDE - SIZE
        GLES20.glUniform4f(uCorner, left, 1f - TOP - SIZE, SIZE, SIZE)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, previousTexId)
    }

    override fun disableResources() = GlUtil.disableResources(aPosition)

    override fun release() = GLES20.glDeleteProgram(program)

    private companion object {
        /** Of both the width and the height, so it has the shape of the main picture however the phone is held. */
        const val SIZE = 0.3f
        const val SIDE = 0.04f
        /** Below what most live apps show over the top of the picture, and below the meters on this phone. */
        const val TOP = 0.14f
        /** The white line around it, where the picture is 16 long. */
        const val EDGE = 0.12f

        const val VERTEX = """
            attribute vec2 aPosition;
            varying vec2 vPoint;
            void main() {
                gl_Position = vec4(aPosition, 0.0, 1.0);
                vPoint = aPosition * 0.5 + 0.5;
            }"""
        const val FRAGMENT = """#extension GL_OES_EGL_image_external : require
            precision highp float;
            uniform sampler2D uMain;
            uniform samplerExternalOES uSecond;
            uniform mat4 uTurn;
            uniform vec4 uCorner;
            uniform vec2 uEdge;
            varying vec2 vPoint;
            void main() {
                vec2 point = (vPoint - uCorner.xy) / uCorner.zw;
                vec2 inside = min(point, 1.0 - point);
                if (any(lessThan(inside, vec2(0.0)))) gl_FragColor = texture2D(uMain, vPoint);
                else if (any(lessThan(inside, uEdge))) gl_FragColor = vec4(1.0);
                else gl_FragColor = texture2D(uSecond, (uTurn * vec4(point, 0.0, 1.0)).xy);
            }"""
    }
}
