package com.example.cznchaoscoach.overlay

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import com.example.cznchaoscoach.data.OcrCropMode
import kotlin.math.roundToInt

/**
 * Android 14/15/16 compliant MediaProjection helper for ON-DEMAND single-frame capture.
 *
 * - Never persists or reuses the permission Intent across sessions.
 * - Registers MediaProjection.Callback BEFORE createVirtualDisplay().
 * - Keeps ImageReader idle with NO polling loop; captures exactly 1 frame when [captureSingleFrame] is called.
 * - Cleans up VirtualDisplay, ImageReader, and MediaProjection cleanly on stop or revocation.
 */
class ScreenCaptureHelper(
    private val context: Context,
    private val onSessionRevoked: () -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var screenWidth = 0
    private var screenHeight = 0
    private var screenDensity = 0

    val isReady: Boolean
        get() = mediaProjection != null && virtualDisplay != null && imageReader != null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            mainHandler.post {
                releaseInternal(stopProjection = false)
                onSessionRevoked()
            }
        }
    }

    fun start(resultCode: Int, data: Intent): Boolean {
        release()

        val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
            ?: return false
        val projection = manager.getMediaProjection(resultCode, data) ?: return false

        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        screenWidth = metrics.widthPixels.coerceAtLeast(1)
        screenHeight = metrics.heightPixels.coerceAtLeast(1)
        screenDensity = metrics.densityDpi.coerceAtLeast(1)

        val thread = HandlerThread("czn_capture_thread").apply { start() }
        captureThread = thread
        captureHandler = Handler(thread.looper)

        // Android 14+ requires registering callback BEFORE creating VirtualDisplay
        projection.registerCallback(projectionCallback, captureHandler)

        val reader = ImageReader.newInstance(
            screenWidth,
            screenHeight,
            PixelFormat.RGBA_8888,
            2
        )

        val display = projection.createVirtualDisplay(
            "CZNChaosCoachCapture",
            screenWidth,
            screenHeight,
            screenDensity,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            captureHandler
        )

        if (display == null) {
            reader.close()
            projection.unregisterCallback(projectionCallback)
            projection.stop()
            thread.quitSafely()
            return false
        }

        mediaProjection = projection
        imageReader = reader
        virtualDisplay = display
        return true
    }

    /**
     * Captures 1 single frame on demand and crops it according to [cropMode].
     * No continuous loop or timer polling.
     */
    fun captureSingleFrame(
        cropMode: OcrCropMode,
        onCaptured: (Bitmap) -> Unit,
        onError: (String) -> Unit
    ) {
        val reader = imageReader
        val handler = captureHandler
        if (mediaProjection == null || reader == null || handler == null) {
            mainHandler.post {
                onError("Mode Tap-to-Scan belum aktif. Mulai ulang dengan izin layar.")
            }
            return
        }

        handler.post {
            try {
                val image = reader.acquireLatestImage()
                if (image == null) {
                    mainHandler.post {
                        onError("Frame layar belum tersedia. Coba tekan Scan lagi.")
                    }
                    return@post
                }

                val fullBitmap = image.use { img -> imageToBitmap(img) }
                if (fullBitmap == null) {
                    mainHandler.post {
                        onError("Gagal memproses frame tangkapan layar.")
                    }
                    return@post
                }

                val cropped = cropBitmap(fullBitmap, cropMode)
                if (cropped !== fullBitmap) {
                    fullBitmap.recycle()
                }

                mainHandler.post {
                    onCaptured(cropped)
                }
            } catch (e: Exception) {
                mainHandler.post {
                    onError("Error tangkap layar: ${e.message ?: "unknown"}")
                }
            }
        }
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        val planes = image.planes
        if (planes.isEmpty()) return null
        val buffer = planes[0].buffer
        val pixelStride = planes[0].pixelStride
        val rowStride = planes[0].rowStride
        val width = image.width
        val height = image.height
        val rowPadding = rowStride - pixelStride * width

        val paddedWidth = width + if (pixelStride > 0) rowPadding / pixelStride else 0
        val padded = Bitmap.createBitmap(paddedWidth.coerceAtLeast(width), height, Bitmap.Config.ARGB_8888)
        padded.copyPixelsFromBuffer(buffer)

        return if (padded.width > width) {
            val trimmed = Bitmap.createBitmap(padded, 0, 0, width, height)
            padded.recycle()
            trimmed
        } else {
            padded
        }
    }

    private fun cropBitmap(source: Bitmap, cropMode: OcrCropMode): Bitmap {
        val w = source.width
        val h = source.height
        return when (cropMode) {
            OcrCropMode.FULL -> source
            OcrCropMode.CENTER_60 -> {
                val cropH = (h * 0.60f).roundToInt().coerceIn(1, h)
                val cropTop = ((h - cropH) / 2f).roundToInt().coerceAtLeast(0)
                Bitmap.createBitmap(source, 0, cropTop, w, cropH)
            }
            OcrCropMode.TOP_45 -> {
                val cropH = (h * 0.45f).roundToInt().coerceIn(1, h)
                Bitmap.createBitmap(source, 0, 0, w, cropH)
            }
        }
    }

    fun release() {
        releaseInternal(stopProjection = true)
    }

    private fun releaseInternal(stopProjection: Boolean) {
        val vd = virtualDisplay
        virtualDisplay = null
        runCatching { vd?.release() }

        val reader = imageReader
        imageReader = null
        runCatching { reader?.close() }

        val proj = mediaProjection
        mediaProjection = null
        if (proj != null) {
            runCatching { proj.unregisterCallback(projectionCallback) }
            if (stopProjection) {
                runCatching { proj.stop() }
            }
        }

        val thread = captureThread
        captureThread = null
        captureHandler = null
        runCatching { thread?.quitSafely() }
    }
}
