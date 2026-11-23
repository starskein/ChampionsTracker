package com.pokechampions.tracker.capture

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
import android.util.Log
import android.view.Display
import androidx.core.app.NotificationCompat
import androidx.core.content.IntentCompat
import com.pokechampions.tracker.MainActivity
import com.pokechampions.tracker.R

/**
 * Phase 0 PoC: MediaProjection으로 화면을 캡처해 게임 화면이 정상적으로 찍히는지(`FLAG_SECURE` 여부) 검증하고,
 * 이후 ROI/템플릿 설계에 쓸 샘플 프레임을 수집하는 포그라운드 서비스.
 *
 * README 3.2 "핵심 구현 규칙 (Android 14+ 대응)"을 따릅니다.
 * 1. `getMediaProjection()` 호출 **전에** `startForeground(type = mediaProjection)`
 * 2. `createVirtualDisplay()` **전에** `registerCallback()`
 * 3. 동의 토큰은 1회성 → 세션마다 새로 동의를 받고, 시스템 재시작([START_NOT_STICKY])하지 않음
 * 4. `createVirtualDisplay()`는 1회만, 회전/크기 변경은 [VirtualDisplay.resize]로 처리
 * 5. `onStop()`에서 자원 해제
 *
 * 프레임은 [ANALYZE_INTERVAL_MS]마다 1장만 분석하고, 직전 저장 프레임과 다를 때만 저장합니다.
 */
class TrackerService : Service() {

    private val captureThread = HandlerThread("capture").apply { start() }
    private val captureHandler = Handler(captureThread.looper)

    private lateinit var frameStore: FrameStore
    private lateinit var notificationManager: NotificationManager

    // 아래 필드는 모두 captureThread에서만 접근
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureWidth = 0
    private var captureHeight = 0
    private var densityDpi = 0
    private var lastAnalyzedAt = 0L
    private var lastSavedSignature: IntArray? = null

    @Volatile private var started = false

    private val projectionCallback = object : MediaProjection.Callback() {
        /** 사용자가 상태 표시줄 칩/시스템 UI에서 공유를 중지한 경우 */
        override fun onStop() {
            Log.i(TAG, "MediaProjection stopped by system/user")
            stopSelf()
        }

        /** Android 14+: 캡처 대상 크기 변경(회전 등) 알림. 낮은 버전에서는 호출되지 않음 */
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
        // 동의 토큰은 재사용할 수 없으므로 시스템에 의한 재시작은 의미가 없음 (규칙 3)
        return START_NOT_STICKY
    }

    private fun handleStart(intent: Intent) {
        if (started) {
            Log.w(TAG, "Capture already running; ignoring duplicate start")
            return
        }
        // 규칙 1: getMediaProjection() 전에 mediaProjection 타입으로 포그라운드 승격
        startAsForeground()

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val data = IntentCompat.getParcelableExtra(intent, EXTRA_RESULT_DATA, Intent::class.java)
        if (resultCode != Activity.RESULT_OK || data == null) {
            Log.w(TAG, "Missing or denied projection consent")
            stopSelf()
            return
        }

        val manager = getSystemService(MediaProjectionManager::class.java)
        val mediaProjection = manager.getMediaProjection(resultCode, data)
        if (mediaProjection == null) {
            Log.e(TAG, "getMediaProjection returned null")
            stopSelf()
            return
        }
        started = true
        captureHandler.post { startCapture(mediaProjection) }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Android 14+는 onCapturedContentResize로 처리 (규칙 4)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val metrics = realDisplayMetrics()
            captureHandler.post { resizeCapture(metrics.widthPixels, metrics.heightPixels) }
        }
    }

    override fun onDestroy() {
        captureHandler.post { releaseCapture() }
        captureThread.quitSafely() // 대기 중인 releaseCapture()까지 처리 후 종료
        CaptureSession.onStopped()
        super.onDestroy()
    }

    // region Capture (captureThread)

    private fun startCapture(mediaProjection: MediaProjection) {
        val metrics = realDisplayMetrics()
        captureWidth = metrics.widthPixels
        captureHeight = metrics.heightPixels
        densityDpi = metrics.densityDpi

        projection = mediaProjection
        // 규칙 2: createVirtualDisplay() 전에 콜백 등록 (미등록 시 Android 14+에서 예외)
        mediaProjection.registerCallback(projectionCallback, captureHandler)

        val reader = createImageReader(captureWidth, captureHeight)
        imageReader = reader
        virtualDisplay = mediaProjection.createVirtualDisplay(
            VIRTUAL_DISPLAY_NAME,
            captureWidth, captureHeight, densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface, null, captureHandler
        )
        CaptureSession.onStarted(captureWidth, captureHeight)
        Log.i(TAG, "Capture started: ${captureWidth}x$captureHeight @${densityDpi}dpi")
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
        lastSavedSignature = null // 해상도가 바뀌면 직후 프레임은 항상 저장
        CaptureSession.onResized(width, height)
        Log.i(TAG, "Capture resized: ${width}x$height")
    }

    private fun onImageAvailable(reader: ImageReader) {
        // 최신 프레임만 가져오고 나머지는 버림 (README 3.2 conflate)
        val image = reader.acquireLatestImage() ?: return
        val bitmap = image.use {
            val now = SystemClock.elapsedRealtime()
            if (now - lastAnalyzedAt < ANALYZE_INTERVAL_MS) return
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
        val savedName = if (FrameAnalyzer.isDuplicate(lastSavedSignature, analysis.signature)) {
            null
        } else {
            frameStore.save(frame)?.also { lastSavedSignature = analysis.signature }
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
            it.unregisterCallback(projectionCallback) // stop()이 onStop()을 다시 부르지 않도록 먼저 해제
            it.stop()
        }
        projection = null
        Log.i(TAG, "Capture released")
    }

    /** RGBA_8888 [Image] → [Bitmap]. 행 끝 패딩(rowStride > width * pixelStride)을 잘라냄 */
    private fun Image.toBitmap(): Bitmap {
        val plane = planes[0]
        val pixelStride = plane.pixelStride
        val rowPadding = plane.rowStride - pixelStride * width
        val padded = Bitmap.createBitmap(width + rowPadding / pixelStride, height, Bitmap.Config.ARGB_8888)
        padded.copyPixelsFromBuffer(plane.buffer)
        if (rowPadding == 0) return padded
        return Bitmap.createBitmap(padded, 0, 0, width, height).also { padded.recycle() }
    }

    // endregion

    /** 시스템 바를 포함한 실제 디스플레이 크기 (Service는 시각적 컨텍스트가 아니므로 DisplayManager 사용) */
    private fun realDisplayMetrics(): DisplayMetrics {
        val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        return DisplayMetrics().also {
            @Suppress("DEPRECATION")
            display.getRealMetrics(it)
        }
    }

    // region Foreground notification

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
        val text = getString(R.string.capture_stats, stats.analyzedFrames, stats.savedFrames, stats.blackFrames)
        notificationManager.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.capture_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.capture_channel_description)
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            REQUEST_OPEN_APP,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopPendingIntent = PendingIntent.getService(
            this,
            REQUEST_STOP,
            stopIntent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_tracker)
            .setContentTitle(getString(R.string.capture_notification_title))
            .setContentText(text)
            .setContentIntent(openAppIntent)
            .addAction(0, getString(R.string.capture_notification_action_stop), stopPendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    // endregion

    companion object {
        private const val TAG = "TrackerService"
        private const val CHANNEL_ID = "capture_service"
        private const val NOTIFICATION_ID = 1002 // OverlayService(1001)와 겹치지 않게
        private const val REQUEST_OPEN_APP = 10
        private const val REQUEST_STOP = 11

        private const val VIRTUAL_DISPLAY_NAME = "PokeTracker"
        private const val MAX_IMAGES = 2

        /** 샘플 수집용 분석 주기. README의 적응형 FPS(1~4fps)는 Phase 3에서 도입 */
        const val ANALYZE_INTERVAL_MS = 2_000L

        private const val ACTION_START = "com.pokechampions.tracker.capture.action.START"
        private const val ACTION_STOP = "com.pokechampions.tracker.capture.action.STOP"
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_RESULT_DATA = "result_data"

        /** MediaProjection 동의 결과를 담아 서비스를 시작하는 Intent (startForegroundService로 실행) */
        fun startIntent(context: Context, resultCode: Int, data: Intent): Intent =
            Intent(context, TrackerService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_RESULT_DATA, data)

        fun stopIntent(context: Context): Intent =
            Intent(context, TrackerService::class.java).setAction(ACTION_STOP)
    }
}
