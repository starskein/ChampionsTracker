package com.pokechampions.tracker.core.capture

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Display
import androidx.core.app.NotificationCompat
import androidx.core.content.IntentCompat
import com.pokechampions.tracker.core.designsystem.R as DesignR
import timber.log.Timber

/**
 * MediaProjection 화면 캡처 포그라운드 서비스 (Android 14+ 규칙 준수).
 *
 * 1. `getMediaProjection()` 호출 전 `startForeground(type = mediaProjection)`
 * 2. `createVirtualDisplay()` 전 `registerCallback()`
 * 3. 동의 토큰 1회성 → `START_NOT_STICKY`
 * 4. `createVirtualDisplay()` 1회 생성, 회전/해상도 변경은 `VirtualDisplay.resize()`
 * 5. `onStop()`에서 자원 해제
 *
 * 상태별 적응형 FPS는 [AdaptiveFpsPolicy]를 따릅니다.
 */
class TrackerService : Service() {

    private val captureThread = HandlerThread("capture").apply { start() }
    private val captureHandler = Handler(captureThread.looper)

    private lateinit var frameStore: FrameStore
    private lateinit var notificationManager: NotificationManager

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureWidth = 0
    private var captureHeight = 0
    private var densityDpi = 0
    private var lastAnalyzedAt = 0L
    private var lastSavedSignature: IntArray? = null
    private var saveSnapshots = false

    @Volatile private var started = false

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            Timber.i("MediaProjection stopped by system/user")
            stopSelf()
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            resizeCapture(width, height)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        frameStore = FrameStore(this)
        notificationManager = getSystemService(NotificationManager::class.java)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> handleStart(intent)
            ACTION_STOP -> stopSelf()
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun handleStart(intent: Intent) {
        if (started) {
            Timber.w("Capture already running; ignoring duplicate start")
            return
        }
        startAsForeground()

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val data = IntentCompat.getParcelableExtra(intent, EXTRA_RESULT_DATA, Intent::class.java)
        saveSnapshots = intent.getBooleanExtra(EXTRA_SAVE_SNAPSHOTS, false)

        if (resultCode != Activity.RESULT_OK || data == null) {
            Timber.w("Missing or denied projection consent")
            stopSelf()
            return
        }

        val manager = getSystemService(MediaProjectionManager::class.java)
        val mediaProjection = manager.getMediaProjection(resultCode, data)
        if (mediaProjection == null) {
            Timber.e("getMediaProjection returned null")
            stopSelf()
            return
        }
        started = true
        captureHandler.post { startCapture(mediaProjection) }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val metrics = realDisplayMetrics()
            captureHandler.post { resizeCapture(metrics.widthPixels, metrics.heightPixels) }
        }
    }

    override fun onDestroy() {
        captureHandler.post { releaseCapture() }
        captureThread.quitSafely()
        CapturePipelineBridge.processor?.onSessionStopped()
        CaptureSession.onStopped()
        super.onDestroy()
    }

    private fun startCapture(mediaProjection: MediaProjection) {
        val metrics = realDisplayMetrics()
        captureWidth = metrics.widthPixels
        captureHeight = metrics.heightPixels
        densityDpi = metrics.densityDpi

        projection = mediaProjection
        mediaProjection.registerCallback(projectionCallback, captureHandler)

        val reader = createImageReader(captureWidth, captureHeight)
        imageReader = reader
        virtualDisplay = mediaProjection.createVirtualDisplay(
            VIRTUAL_DISPLAY_NAME,
            captureWidth,
            captureHeight,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            captureHandler,
        )
        CaptureSession.onStarted(captureWidth, captureHeight)
        Timber.i("Capture started: %dx%d @%ddpi", captureWidth, captureHeight, densityDpi)
    }

    private fun createImageReader(width: Int, height: Int): ImageReader =
        ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, MAX_IMAGES).apply {
            setOnImageAvailableListener(::onImageAvailable, captureHandler)
        }

    private fun resizeCapture(width: Int, height: Int) {
        val display = virtualDisplay ?: return
        val isInvalidSize = width <= 0 || height <= 0
        val isUnchanged = width == captureWidth && height == captureHeight
        if (isInvalidSize || isUnchanged) return

        val oldReader = imageReader
        val newReader = createImageReader(width, height)
        display.resize(width, height, densityDpi)
        display.surface = newReader.surface
        imageReader = newReader
        oldReader?.close()

        captureWidth = width
        captureHeight = height
        lastSavedSignature = null
        CaptureSession.onResized(width, height)
        Timber.i("Capture resized: %dx%d", width, height)
    }

    private fun onImageAvailable(reader: ImageReader) {
        val image = reader.acquireLatestImage() ?: return
        val intervalMs = AdaptiveFpsPolicy.intervalMs(CaptureSession.stats.value.screenState)
        val bitmap = image.use {
            val now = SystemClock.elapsedRealtime()
            if (now - lastAnalyzedAt < intervalMs) return
            lastAnalyzedAt = now
            it.toBitmap()
        }
        try {
            processFrame(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    private fun processFrame(frame: Bitmap) {
        val analysis = FrameAnalyzer.analyze(frame)
        if (!analysis.isBlack) {
            CapturePipelineBridge.processor?.onFrame(frame, System.currentTimeMillis())
        }
        val shouldSave = saveSnapshots && !FrameAnalyzer.isDuplicate(lastSavedSignature, analysis.signature)
        val savedName = if (shouldSave) {
            frameStore.save(frame)?.also { lastSavedSignature = analysis.signature }
        } else {
            null
        }
        CaptureSession.onFrameProcessed(analysis.isBlack, savedName)
        updateNotification()
    }

    private fun releaseCapture() {
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        projection?.let {
            it.unregisterCallback(projectionCallback)
            it.stop()
        }
        projection = null
        Timber.i("Capture released")
    }

    private fun Image.toBitmap(): Bitmap {
        val plane = planes[0]
        val pixelStride = plane.pixelStride
        val rowPadding = plane.rowStride - pixelStride * width
        val padded = Bitmap.createBitmap(width + rowPadding / pixelStride, height, Bitmap.Config.ARGB_8888)
        padded.copyPixelsFromBuffer(plane.buffer)
        if (rowPadding == 0) return padded
        return Bitmap.createBitmap(padded, 0, 0, width, height).also { padded.recycle() }
    }

    private fun realDisplayMetrics(): DisplayMetrics {
        val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        return DisplayMetrics().also {
            @Suppress("DEPRECATION")
            display.getRealMetrics(it)
        }
    }

    private fun startAsForeground() {
        createNotificationChannel()
        val notification = buildNotification(getString(R.string.capture_notification_text_idle))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification() {
        val stats = CaptureSession.stats.value
        val text = getString(
            R.string.capture_notification_stats,
            stats.screenState.labelKo,
            stats.analyzedFrames,
            stats.savedFrames,
        )
        notificationManager.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.capture_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.capture_channel_description)
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val openAppIntent = launchIntent?.let {
            PendingIntent.getActivity(
                this,
                REQUEST_OPEN_APP,
                it,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            REQUEST_STOP,
            stopIntent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(DesignR.drawable.ic_stat_tracker)
            .setContentTitle(getString(R.string.capture_notification_title))
            .setContentText(text)
            .apply { if (openAppIntent != null) setContentIntent(openAppIntent) }
            .addAction(0, getString(R.string.capture_notification_action_stop), stopPendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "capture_service"
        private const val NOTIFICATION_ID = 1002
        private const val REQUEST_OPEN_APP = 10
        private const val REQUEST_STOP = 11
        private const val VIRTUAL_DISPLAY_NAME = "PokeTracker"
        private const val MAX_IMAGES = 2

        private const val ACTION_START = "com.pokechampions.tracker.core.capture.action.START"
        private const val ACTION_STOP = "com.pokechampions.tracker.core.capture.action.STOP"
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_RESULT_DATA = "result_data"
        private const val EXTRA_SAVE_SNAPSHOTS = "save_snapshots"

        fun startIntent(
            context: Context,
            resultCode: Int,
            data: Intent,
            saveSnapshots: Boolean = false,
        ): Intent = Intent(context, TrackerService::class.java)
            .setAction(ACTION_START)
            .putExtra(EXTRA_RESULT_CODE, resultCode)
            .putExtra(EXTRA_RESULT_DATA, data)
            .putExtra(EXTRA_SAVE_SNAPSHOTS, saveSnapshots)

        fun stopIntent(context: Context): Intent =
            Intent(context, TrackerService::class.java).setAction(ACTION_STOP)
    }
}
