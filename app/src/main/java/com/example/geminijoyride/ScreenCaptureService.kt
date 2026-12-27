package com.example.geminijoyride

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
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
        @Volatile var onStatus: ((String) -> Unit)? = null
        @Volatile var lastStatus: String = ""
        const val EXTRA_API_KEY = "api_key"
        private const val ACTION_STOP = "stop"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        private const val SESSION_TIMEOUT_MS = 10 * 60 * 1000L
        private const val JPEG_QUALITY = 40
    }

    private var mediaProjection: MediaProjection? = null
    private var client: GeminiLiveClient? = null
    private var audio: AudioStreamer? = null
    private var speech: SpeechInput? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var screenWidth = 0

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

        startForeground(1, notification("Connecting\u2026"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        mainHandler.postDelayed(autoStopRunnable, SESSION_TIMEOUT_MS)
    }

    private fun notification(message: String): Notification {
        val stop = PendingIntent.getService(this, 0,
            Intent(this, ScreenCaptureService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "gemini_joyride_channel")
            .setContentTitle("Gemini Joyride")
            .setContentText(if (message.startsWith("Connected")) "Running" else message)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setColor(0xFF5CA0FF.toInt())
            .setColorized(true)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    fun startProjection(projection: MediaProjection, width: Int, height: Int, dpi: Int) {
        mediaProjection = projection
        captureThread = HandlerThread("ScreenCaptureThread", Process.THREAD_PRIORITY_URGENT_DISPLAY).apply { start() }
        captureHandler = Handler(captureThread!!.looper)

        // Longest side at most 768 pixels, to save data
        val scale = minOf(0.5f, 768f / maxOf(width, height))
        val scaledWidth = (width * scale).toInt()
        val scaledHeight = (height * scale).toInt()
        screenWidth = scaledWidth
        imageReader = ImageReader.newInstance(scaledWidth, scaledHeight, PixelFormat.RGBA_8888, 2)
        imageReader?.setOnImageAvailableListener({ reader ->
            val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val plane = image.planes[0]
                val bmpWidth = plane.rowStride / plane.pixelStride
                var bmp = reusableBitmap
                if (bmp == null || bmp.width != bmpWidth) {
                    bmp = Bitmap.createBitmap(bmpWidth, scaledHeight, Bitmap.Config.ARGB_8888)
                    reusableBitmap = bmp
                }
                // Kept on the phone; uploaded only when the model asks
                bmp.copyPixelsFromBuffer(plane.buffer)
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

    private fun sendFrame(live: GeminiLiveClient, done: () -> Unit) {
        captureHandler?.post {
            reusableBitmap?.let { bmp ->
                val frame = if (bmp.width != screenWidth) Bitmap.createBitmap(bmp, 0, 0, screenWidth, bmp.height) else bmp
                jpegOut.reset()
                frame.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, jpegOut)
                if (frame !== bmp) frame.recycle()
                live.sendImageFrame(Base64.encodeToString(jpegOut.toByteArray(), Base64.NO_WRAP))
            }
            done()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (mediaProjection != null) return START_NOT_STICKY
        val data = intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        if (intent == null || data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val projection = getSystemService(MediaProjectionManager::class.java)
            .getMediaProjection(intent.getIntExtra(EXTRA_RESULT_CODE, 0), data)
        if (projection == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        // Mandatory on Android 14+ before createVirtualDisplay
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() = stopSelf()
        }, mainHandler)
        val metrics = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        getSystemService(DisplayManager::class.java)
            .getDisplay(android.view.Display.DEFAULT_DISPLAY).getRealMetrics(metrics)
        val streamer = AudioStreamer(onSilence = { client?.endAudio() }) { client?.sendAudio(it) }
        audio = streamer
        lateinit var live: GeminiLiveClient
        live = GeminiLiveClient(
            applicationContext,
            intent.getStringExtra(EXTRA_API_KEY).orEmpty(),
            onReady = {
                mainHandler.post {
                    if (audio !== streamer) return@post
                    val voice = getSharedPreferences("joyride", MODE_PRIVATE).getString("voice", "whisper")
                    streamer.start(recordMic = voice == "gemini")
                    if (voice == "gemini" || speech != null) return@post
                    val heard = { text: String ->
                        ScreenControlService.instance?.overlay?.status("Heard: $text")
                        if (!FastCommands.run(applicationContext, text)) client?.sendText(text)
                        Unit
                    }
                    speech = (if (voice == "phone") PhoneSpeech(this, { streamer.isPlaying }, heard, ::report)
                        else WhisperSpeech(applicationContext, { streamer.isPlaying }, heard, ::report))
                        .also { it.start() }
                }
            },
            onAudio = streamer::play,
            onInterrupted = streamer::interrupt,
            onLook = { done -> sendFrame(live, done) },
            onStatus = ::report
        )
        client = live
        ScreenControlService.instance?.overlay?.show()
        report("Connecting\u2026")
        live.connect()
        startProjection(projection, metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        client?.disconnect()
        client = null
        speech?.stop()
        speech = null
        audio?.stop()
        audio = null
        report("Stopped")
        ScreenControlService.instance?.overlay?.hide()
        mainHandler.removeCallbacks(autoStopRunnable)
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        mediaProjection?.stop()
        mediaProjection = null
        captureThread?.quitSafely()
        captureThread?.join(500)
        reusableBitmap?.recycle()
        reusableBitmap = null
        captureThread = null
        super.onDestroy()
    }

    private fun report(message: String) {
        lastStatus = message
        ScreenControlService.instance?.overlay?.status(message)
        if (isRunning) getSystemService(NotificationManager::class.java).notify(1, notification(message))
        mainHandler.post { onStatus?.invoke(message) }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
