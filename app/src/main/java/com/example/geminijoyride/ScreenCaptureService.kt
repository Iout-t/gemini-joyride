package com.example.geminijoyride

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.util.Base64
import java.io.ByteArrayOutputStream

class ScreenCaptureService : Service() {

    companion object {
        @Volatile var isRunning: Boolean = false
        private const val SESSION_TIMEOUT_MS = 10 * 60 * 1000L
        private const val FRAME_INTERVAL_MS = 500L
        private const val JPEG_QUALITY = 50
    }

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastFrameTimeMs = 0L

    private var reusableBitmap: Bitmap? = null
    private val jpegOut = ByteArrayOutputStream(32 * 1024)

    private val autoStopRunnable = Runnable { stopSelf() }

    override fun onCreate() {
        super.onCreate()
        isRunning = true

        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GeminiJoyride::CaptureLock").apply {
            acquire(SESSION_TIMEOUT_MS)
        }

        val channelId = "gemini_joyride_channel"
        val channel = NotificationChannel(channelId, "Gemini Joyride", NotificationManager.IMPORTANCE_LOW)
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)

        val notification = Notification.Builder(this, channelId)
            .setContentTitle("Gemini Joyride Active")
            .setContentText("Low-latency screen & voice session running (auto-stops after 10 min)")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
        startForeground(1, notification)
        mainHandler.postDelayed(autoStopRunnable, SESSION_TIMEOUT_MS)
    }

    fun startProjection(projection: MediaProjection, width: Int, height: Int, dpi: Int, onFrameBase64: (String) -> Unit) {
        mediaProjection = projection
        captureThread = HandlerThread("ScreenCaptureThread", Process.THREAD_PRIORITY_URGENT_DISPLAY).apply { start() }
        captureHandler = Handler(captureThread!!.looper)

        val scaledWidth = (width / 2).coerceAtLeast(360)
        val scaledHeight = (height / 2).coerceAtLeast(640)
        imageReader = ImageReader.newInstance(scaledWidth, scaledHeight, PixelFormat.RGBA_8888, 2)
        imageReader?.setOnImageAvailableListener({ reader ->
            val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            val now = System.currentTimeMillis()
            if (now - lastFrameTimeMs < FRAME_INTERVAL_MS) {
                image.close()
                return@setOnImageAvailableListener
            }
            lastFrameTimeMs = now
            try {
                val plane = image.planes[0]
                val buffer = plane.buffer
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * scaledWidth
                val bmpWidth = scaledWidth + rowPadding / pixelStride

                var bmp = reusableBitmap
                if (bmp == null || bmp.width != bmpWidth || bmp.height != scaledHeight || bmp.isRecycled) {
                    bmp?.recycle()
                    bmp = Bitmap.createBitmap(bmpWidth, scaledHeight, Bitmap.Config.ARGB_8888)
                    reusableBitmap = bmp
                }
                bmp.copyPixelsFromBuffer(buffer)

                val frame = if (rowPadding != 0) {
                    Bitmap.createBitmap(bmp, 0, 0, scaledWidth, scaledHeight)
                } else {
                    bmp
                }
                jpegOut.reset()
                frame.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, jpegOut)
                if (frame !== bmp) frame.recycle()

                onFrameBase64(Base64.encodeToString(jpegOut.toByteArray(), Base64.NO_WRAP))
            } finally {
                image.close()
            }
        }, captureHandler)

        virtualDisplay = projection.createVirtualDisplay(
            "GeminiJoyrideCapture",
            scaledWidth, scaledHeight, dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, captureHandler
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        isRunning = false
        mainHandler.removeCallbacks(autoStopRunnable)
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        mediaProjection?.stop()
        mediaProjection = null
        reusableBitmap?.recycle()
        reusableBitmap = null
        captureThread?.quitSafely()
        captureThread = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
