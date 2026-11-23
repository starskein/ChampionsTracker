package com.pokechampions.tracker.overlay

import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import androidx.core.app.NotificationCompat
import com.pokechampions.tracker.MainActivity
import com.pokechampions.tracker.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * 화면 위에 항상 떠 있는 플로팅 위젯을 관리하는 포그라운드 서비스.
 *
 * - [onCreate]에서 알림을 띄워 포그라운드로 승격한 뒤, [WindowManager]에 `layout_overlay`를 추가합니다.
 * - 버블은 드래그로 이동할 수 있고, 손을 떼면 가까운 화면 가장자리로 스냅됩니다.
 *   (README 4.x: 버블이 인식 ROI를 가리지 않도록 가장자리 고정)
 * - 탭하면 앱 화면을 열고, 알림의 "중지" 액션으로 서비스를 종료합니다.
 */
class OverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var layoutParams: WindowManager.LayoutParams
    private var overlayView: View? = null
    private var snapAnimator: ValueAnimator? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()

        // 1) 포그라운드 승격: startForegroundService() 후 수 초 안에 반드시 호출해야 함
        startAsForeground()

        // 2) 권한이 회수된 상태로 재시작된 경우 방어
        if (!Settings.canDrawOverlays(this)) {
            Log.w(TAG, "SYSTEM_ALERT_WINDOW permission missing. Stopping service.")
            stopSelf()
            return
        }

        // 3) WindowManager에 플로팅 위젯 추가
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        addOverlayView()
        _isRunning.value = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
        }
        // 사용자가 명시적으로 켜고 끄는 위젯이므로 시스템에 의해 종료되면 자동 재시작하지 않음
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // 회전 등으로 화면 크기가 바뀌면 버블이 화면 밖으로 나가지 않도록 재배치
        overlayView?.post { snapToEdge(animate = false) }
    }

    override fun onDestroy() {
        snapAnimator?.cancel()
        snapAnimator = null
        overlayView?.let { view ->
            if (view.isAttachedToWindow) windowManager.removeView(view)
        }
        overlayView = null
        _isRunning.value = false
        super.onDestroy()
    }

    // region Foreground notification

    private fun startAsForeground() {
        createNotificationChannel()
        val notification = buildNotification()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14+: Manifest에 선언한 foregroundServiceType과 일치하는 타입을 명시해야 함
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        // minSdk 26이므로 채널 생성은 항상 필요
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.overlay_channel_name),
            NotificationManager.IMPORTANCE_LOW // 소리/진동 없이 조용히 표시
        ).apply {
            description = getString(R.string.overlay_channel_description)
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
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
            .setContentTitle(getString(R.string.overlay_notification_title))
            .setContentText(getString(R.string.overlay_notification_text))
            .setContentIntent(openAppIntent)
            .addAction(0, getString(R.string.overlay_notification_action_stop), stopPendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    // endregion

    // region Overlay window

    private fun addOverlayView() {
        layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // NOT_FOCUSABLE: 키 입력/포커스를 게임에서 뺏지 않음 (버블 영역 밖 터치는 게임으로 전달)
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = (resources.displayMetrics.heightPixels * INITIAL_Y_RATIO).roundToInt()
        }

        val view = LayoutInflater.from(this).inflate(R.layout.layout_overlay, null)
        view.findViewById<View>(R.id.overlay_bubble).apply {
            setOnTouchListener(BubbleTouchListener(this@OverlayService))
            setOnClickListener { openApp() }
        }

        windowManager.addView(view, layoutParams)
        overlayView = view
    }

    private fun openApp() {
        // SYSTEM_ALERT_WINDOW 권한 + 보이는 오버레이 창이 있으므로 백그라운드 액티비티 시작이 허용됨
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        startActivity(intent)
    }

    private fun moveTo(x: Int, y: Int) {
        val view = overlayView ?: return
        if (!view.isAttachedToWindow) return
        layoutParams.x = x
        layoutParams.y = y
        windowManager.updateViewLayout(view, layoutParams)
    }

    /** 버블을 가까운 좌/우 가장자리로 붙이고, 세로 위치는 화면 안으로 제한 */
    private fun snapToEdge(animate: Boolean = true) {
        val view = overlayView ?: return
        val (screenWidth, screenHeight) = screenSize()
        val maxX = (screenWidth - view.width).coerceAtLeast(0)
        val maxY = (screenHeight - view.height).coerceAtLeast(0)

        val startX = layoutParams.x
        val targetX = if (startX + view.width / 2 < screenWidth / 2) 0 else maxX
        val targetY = layoutParams.y.coerceIn(0, maxY)

        snapAnimator?.cancel()
        if (!animate) {
            moveTo(targetX, targetY)
            return
        }
        snapAnimator = ValueAnimator.ofInt(startX, targetX).apply {
            duration = SNAP_DURATION_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener { moveTo(it.animatedValue as Int, targetY) }
            start()
        }
    }

    private fun screenSize(): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val metrics = resources.displayMetrics
            metrics.widthPixels to metrics.heightPixels
        }

    /**
     * 드래그 이동 + 탭 구분 처리.
     * touchSlop 이상 움직이면 드래그로 판단하고, 그렇지 않으면 performClick()으로 클릭 이벤트를 전달합니다.
     */
    private inner class BubbleTouchListener(context: Context) : View.OnTouchListener {
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        private var initialX = 0
        private var initialY = 0
        private var downRawX = 0f
        private var downRawY = 0f
        private var isDragging = false

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snapAnimator?.cancel()
                    initialX = layoutParams.x
                    initialY = layoutParams.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    isDragging = false
                    v.animate().scaleX(PRESSED_SCALE).scaleY(PRESSED_SCALE).setDuration(PRESS_ANIM_MS).start()
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!isDragging && hypot(dx, dy) > touchSlop) isDragging = true
                    if (isDragging) {
                        moveTo(initialX + dx.roundToInt(), (initialY + dy.roundToInt()).coerceAtLeast(0))
                    }
                }

                MotionEvent.ACTION_UP -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(PRESS_ANIM_MS).start()
                    if (isDragging) snapToEdge() else v.performClick()
                }

                MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(PRESS_ANIM_MS).start()
                    if (isDragging) snapToEdge()
                }
            }
            return true
        }
    }

    // endregion

    companion object {
        private const val TAG = "OverlayService"
        private const val CHANNEL_ID = "overlay_service"
        private const val NOTIFICATION_ID = 1001
        private const val REQUEST_OPEN_APP = 0
        private const val REQUEST_STOP = 1

        private const val INITIAL_Y_RATIO = 0.3f
        private const val SNAP_DURATION_MS = 250L
        private const val PRESS_ANIM_MS = 100L
        private const val PRESSED_SCALE = 0.9f

        const val ACTION_STOP = "com.pokechampions.tracker.overlay.action.STOP"

        private val _isRunning = MutableStateFlow(false)

        /** UI에서 위젯 실행 상태를 관찰하기 위한 Flow (같은 프로세스 내에서만 유효) */
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun startIntent(context: Context): Intent = Intent(context, OverlayService::class.java)

        fun stopIntent(context: Context): Intent =
            Intent(context, OverlayService::class.java).setAction(ACTION_STOP)
    }
}
