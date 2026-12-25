package com.example.cznchaoscoach.overlay

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.cznchaoscoach.R
import com.example.cznchaoscoach.data.AppPreferences
import com.example.cznchaoscoach.ocr.OcrProcessor
import com.example.cznchaoscoach.ui.MainActivity
import kotlin.math.abs

/**
 * Foreground service hosting the draggable floating bubble and compact 3-tab overlay panel.
 *
 * - Default WindowManager flag includes FLAG_NOT_FOCUSABLE so game input is never stolen.
 * - Releases FLAG_NOT_FOCUSABLE only while user edits text/number fields inside the panel.
 * - Supports Manual-Only mode and Tap-to-Scan (MediaProjection) mode.
 * - Strictly complies with Android 14/15/16 MediaProjection foreground service rules.
 */
class FloatingOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var prefs: AppPreferences
    private lateinit var ocrProcessor: OcrProcessor
    private lateinit var captureHelper: ScreenCaptureHelper

    private var bubbleView: ImageView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    private var panelView: OverlayPanelView? = null
    private var panelParams: WindowManager.LayoutParams? = null

    private var isPanelExpanded = false
    private var isScanModeActive = false
    private var isFocusableEnabled = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        prefs = AppPreferences(this)
        ocrProcessor = OcrProcessor()
        captureHelper = ScreenCaptureHelper(this) {
            isScanModeActive = false
            panelView?.onScanAvailabilityChanged()
            panelView?.onOcrError("Izin tangkap layar berakhir. Mulai ulang mode Tap-to-Scan.")
            updateNotification(isScanModeActive)
        }
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_REFRESH_DATA -> {
                panelView?.reloadDataFromDisk()
                return START_NOT_STICKY
            }
            ACTION_START_SCAN -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                @Suppress("DEPRECATION")
                val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }

                // Start foreground WITH mediaProjection type before creating projection (Android 14+)
                val fgOk = runCatching {
                    startForegroundCompat(useMediaProjectionType = true, scanActive = true)
                }.onFailure { e ->
                    Toast.makeText(
                        this,
                        "Gagal memulai layanan scan: ${e.message ?: e.javaClass.simpleName}",
                        Toast.LENGTH_LONG
                    ).show()
                }.isSuccess

                if (!fgOk) {
                    stopSelf()
                    return START_NOT_STICKY
                }

                if (resultCode == Activity.RESULT_OK && data != null) {
                    val started = runCatching { captureHelper.start(resultCode, data) }.getOrElse { e ->
                        Toast.makeText(
                            this,
                            "Gagal memulai tangkap layar: ${e.message ?: e.javaClass.simpleName}",
                            Toast.LENGTH_LONG
                        ).show()
                        false
                    }
                    isScanModeActive = started
                    updateNotification(isScanModeActive)
                } else {
                    isScanModeActive = false
                    updateNotification(false)
                }
                if (!ensureOverlayViews()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                panelView?.onScanAvailabilityChanged()
            }
            ACTION_START_MANUAL, null -> {
                captureHelper.release()
                isScanModeActive = false
                // Do NOT startForeground() with mediaProjection type in manual mode on Android 14/15/16
                runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                updateNotification(false)
                if (!ensureOverlayViews()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                panelView?.onScanAvailabilityChanged()
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat(useMediaProjectionType: Boolean, scanActive: Boolean) {
        val notification = buildNotification(scanActive)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val type = if (useMediaProjectionType) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            } else {
                0
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && type != 0) {
                startForeground(NOTIF_ID, notification, type)
            } else {
                startForeground(NOTIF_ID, notification)
            }
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(scanActive: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, FloatingOverlayService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bubble_coach)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(
                getString(if (scanActive) R.string.notif_text_scan else R.string.notif_text_manual)
            )
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(0, getString(R.string.action_stop_close), stopIntent)
            .build()
    }

    private fun updateNotification(scanActive: Boolean) {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, buildNotification(scanActive))
        }
    }

    private fun ensureOverlayViews(): Boolean {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Izin Overlay belum aktif.", Toast.LENGTH_SHORT).show()
            return false
        }
        return runCatching {
            if (bubbleView == null) {
                createBubbleView()
            }
            if (panelView == null) {
                createPanelView()
            }
            true
        }.onFailure { e ->
            Toast.makeText(
                this,
                "Gagal menampilkan floating: ${e.message ?: e.javaClass.simpleName}",
                Toast.LENGTH_LONG
            ).show()
        }.getOrDefault(false)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createBubbleView() {
        val sizePx = dp(48)
        val bubble = ImageView(this).apply {
            setImageResource(R.drawable.ic_bubble_coach)
            background = ContextCompat.getDrawable(this@FloatingOverlayService, R.drawable.bg_floating_bubble)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            elevation = dp(6).toFloat()
        }

        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(180)
        }

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        bubble.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) {
                        moved = true
                    }
                    params.x = initialX + dx
                    params.y = initialY + dy
                    runCatching { windowManager.updateViewLayout(bubble, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        togglePanel()
                    } else {
                        snapBubbleToEdge(bubble, params)
                    }
                    true
                }
                else -> false
            }
        }

        bubbleView = bubble
        bubbleParams = params
        windowManager.addView(bubble, params)
    }

    private fun snapBubbleToEdge(bubble: View, params: WindowManager.LayoutParams) {
        val metrics = screenMetrics()
        val midX = metrics.widthPixels / 2
        val center = params.x + params.width / 2
        params.x = if (center < midX) dp(6) else (metrics.widthPixels - params.width - dp(6)).coerceAtLeast(0)
        params.y = params.y.coerceIn(dp(24), (metrics.heightPixels - params.height - dp(24)).coerceAtLeast(dp(24)))
        runCatching { windowManager.updateViewLayout(bubble, params) }
    }

    private fun createPanelView() {
        val metrics = screenMetrics()
        val panelWidth = minOf(dp(330), (metrics.widthPixels - dp(20)).coerceAtLeast(dp(240)))
        val panelHeight = minOf(dp(440), (metrics.heightPixels * 0.72f).toInt().coerceAtLeast(dp(260)))

        val themedContext = ContextThemeWrapper(this, R.style.Theme_CZNChaosCoach)
        val panel = OverlayPanelView(
            context = themedContext,
            canScanScreen = { isScanModeActive && captureHelper.isReady },
            onScanRequested = { performSingleOcrScan() },
            onRequestFocusMode = { wantFocus -> setPanelFocusable(wantFocus) },
            onCollapse = { collapsePanel() },
            onCloseService = { stopSelf() }
        ).apply {
            visibility = View.GONE
        }

        val params = WindowManager.LayoutParams(
            panelWidth,
            panelHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = ((metrics.widthPixels - panelWidth) / 2).coerceAtLeast(dp(8))
            y = dp(48)
        }

        panelView = panel
        panelParams = params
        windowManager.addView(panel, params)
    }

    private fun togglePanel() {
        if (isPanelExpanded) collapsePanel() else expandPanel()
    }

    private fun expandPanel() {
        val panel = panelView ?: return
        panel.reloadDataFromDisk()
        panel.visibility = View.VISIBLE
        bubbleView?.visibility = View.GONE
        setPanelFocusable(false)
        isPanelExpanded = true
    }

    private fun collapsePanel() {
        val panel = panelView ?: return
        setPanelFocusable(false)
        panel.visibility = View.GONE
        bubbleView?.visibility = View.VISIBLE
        isPanelExpanded = false
    }

    private fun setPanelFocusable(focusable: Boolean) {
        if (isFocusableEnabled == focusable) return
        val panel = panelView ?: return
        val params = panelParams ?: return
        isFocusableEnabled = focusable
        params.flags = if (focusable) {
            params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        } else {
            params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        runCatching { windowManager.updateViewLayout(panel, params) }
    }

    private fun performSingleOcrScan() {
        val panel = panelView ?: return
        if (!captureHelper.isReady) {
            panel.onOcrError("Mode Tap-to-Scan belum aktif.")
            return
        }

        panel.onOcrStarted()
        // Temporarily hide overlay panel so it doesn't block the game text being captured
        panel.visibility = View.INVISIBLE

        panel.postDelayed({
            captureHelper.captureSingleFrame(
                cropMode = prefs.ocrCropMode,
                onCaptured = { bitmap ->
                    panel.visibility = View.VISIBLE
                    ocrProcessor.recognizeText(
                        bitmap = bitmap,
                        onSuccess = { text ->
                            bitmap.recycle()
                            panel.onOcrTextReady(text)
                        },
                        onError = { err ->
                            bitmap.recycle()
                            panel.onOcrError("OCR gagal: ${err.message ?: "error"}")
                        }
                    )
                },
                onError = { msg ->
                    panel.visibility = View.VISIBLE
                    panel.onOcrError(msg)
                }
            )
        }, 120L)
    }

    private fun screenMetrics(): DisplayMetrics {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getMetrics(metrics)
        return metrics
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        super.onDestroy()
        captureHelper.release()
        ocrProcessor.close()
        bubbleView?.let { runCatching { windowManager.removeView(it) } }
        panelView?.let { runCatching { windowManager.removeView(it) } }
        bubbleView = null
        panelView = null
    }

    companion object {
        private const val CHANNEL_ID = "czn_overlay_channel"
        private const val NOTIF_ID = 4201

        const val ACTION_START_MANUAL = "com.example.cznchaoscoach.ACTION_START_MANUAL"
        const val ACTION_START_SCAN = "com.example.cznchaoscoach.ACTION_START_SCAN"
        const val ACTION_REFRESH_DATA = "com.example.cznchaoscoach.ACTION_REFRESH_DATA"
        const val ACTION_STOP = "com.example.cznchaoscoach.ACTION_STOP"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        fun startManual(context: Context) {
            val intent = Intent(context, FloatingOverlayService::class.java).apply {
                action = ACTION_START_MANUAL
            }
            context.startService(intent)
        }

        fun startWithProjection(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, FloatingOverlayService::class.java).apply {
                action = ACTION_START_SCAN
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            context.startForegroundService(intent)
        }

        fun refreshData(context: Context) {
            val intent = Intent(context, FloatingOverlayService::class.java).apply {
                action = ACTION_REFRESH_DATA
            }
            runCatching { context.startService(intent) }
        }
    }
}
