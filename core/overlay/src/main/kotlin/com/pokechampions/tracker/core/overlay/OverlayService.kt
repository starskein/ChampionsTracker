package com.pokechampions.tracker.core.overlay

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
import android.view.Gravity
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.pokechampions.tracker.core.capture.CaptureSession
import com.pokechampions.tracker.core.data.repository.MatchRepository
import com.pokechampions.tracker.core.data.repository.UserPreferencesRepository
import com.pokechampions.tracker.core.designsystem.R as DesignR
import com.pokechampions.tracker.core.designsystem.theme.PokeChampionsTrackerTheme
import com.pokechampions.tracker.core.model.BattleResult
import com.pokechampions.tracker.core.model.Match
import com.pokechampions.tracker.core.model.ScreenState
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.Calendar
import java.util.UUID
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * 게임 위에 표시되는 Compose 기반 플로팅 버블 & 퀵패널 포그라운드 서비스.
 *
 * - 버블: 드래그 이동 + 가장자리 스냅 + [CaptureSession] 상태 색상
 * - 퀵패널: 오늘의 전적 실시간 표시 + 원탭 수동 승/패 기록 (Room DB 즉시 저장)
 */
@AndroidEntryPoint
class OverlayService : Service() {

    @Inject lateinit var matchRepository: MatchRepository
    @Inject lateinit var preferencesRepository: UserPreferencesRepository

    private lateinit var windowManager: WindowManager
    private lateinit var layoutParams: WindowManager.LayoutParams
    private var composeView: ComposeView? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null
    private var snapAnimator: ValueAnimator? = null

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val uiState = MutableStateFlow(OverlayUiState())
    private var feedbackJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startAsForeground()

        if (!Settings.canDrawOverlays(this)) {
            Timber.w("SYSTEM_ALERT_WINDOW permission missing. Stopping OverlayService.")
            stopSelf()
            return
        }

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        addOverlayComposeView()
        observeState()
        _isRunning.value = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        composeView?.post { snapToEdge(animate = false) }
    }

    override fun onDestroy() {
        snapAnimator?.cancel()
        snapAnimator = null
        serviceScope.cancel()
        composeView?.let { view ->
            if (view.isAttachedToWindow) windowManager.removeView(view)
        }
        composeView = null
        lifecycleOwner?.onDestroy()
        lifecycleOwner = null
        _isRunning.value = false
        CaptureSession.updateOverlayExpanded(false)
        super.onDestroy()
    }

    private fun observeState() {
        serviceScope.launch {
            combine(
                CaptureSession.stats,
                matchRepository.observeMatches(),
            ) { captureStats, matches ->
                val startOfDay = startOfTodayMillis()
                val todayMatches = matches.filter { (it.endedAt ?: it.startedAt) >= startOfDay }
                Triple(
                    captureStats,
                    todayMatches.count { it.result == BattleResult.WIN },
                    todayMatches.count { it.result == BattleResult.LOSE },
                )
            }.collect { (captureStats, wins, losses) ->
                val enteredPreview = captureStats.screenState == ScreenState.TEAM_PREVIEW &&
                    uiState.value.screenState != ScreenState.TEAM_PREVIEW
                val shouldCollapse = enteredPreview && uiState.value.isExpanded
                uiState.update {
                    it.copy(
                        isCapturing = captureStats.isRunning,
                        screenState = captureStats.screenState,
                        isExpanded = if (shouldCollapse) false else it.isExpanded,
                        todayWins = wins,
                        todayLosses = losses,
                    )
                }
                if (shouldCollapse) {
                    CaptureSession.updateOverlayExpanded(false)
                    composeView?.post { snapToEdge(animate = true) }
                }
            }
        }
    }

    private fun addOverlayComposeView() {
        layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = (resources.displayMetrics.heightPixels * INITIAL_Y_RATIO).roundToInt()
        }

        val owner = OverlayLifecycleOwner().also { it.onCreate() }
        lifecycleOwner = owner

        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setContent {
                PokeChampionsTrackerTheme {
                    val state by uiState.collectAsState()
                    OverlayRoot(
                        state = state,
                        onToggleExpand = ::toggleExpanded,
                        onDrag = ::dragBy,
                        onDragEnd = { snapToEdge(animate = true) },
                        onRecordResult = ::recordManualResult,
                        onOpenApp = ::openApp,
                        onStopOverlay = { stopSelf() },
                    )
                }
            }
        }

        windowManager.addView(view, layoutParams)
        composeView = view
    }

    private fun toggleExpanded() {
        val nextExpanded = !uiState.value.isExpanded
        uiState.update { it.copy(isExpanded = nextExpanded) }
        CaptureSession.updateOverlayExpanded(nextExpanded)
        composeView?.post {
            if (!nextExpanded) {
                snapToEdge(animate = true)
            } else {
                clampInsideScreen()
            }
        }
    }

    private fun dragBy(dx: Float, dy: Float) {
        snapAnimator?.cancel()
        moveTo(
            x = layoutParams.x + dx.roundToInt(),
            y = (layoutParams.y + dy.roundToInt()).coerceAtLeast(0),
        )
    }

    private fun recordManualResult(result: BattleResult) {
        serviceScope.launch {
            val now = System.currentTimeMillis()
            val activeTeamId = preferencesRepository.userPreferences.first().activeTeamId
            matchRepository.saveMatch(
                Match(
                    sessionUuid = UUID.randomUUID().toString(),
                    myTeamId = activeTeamId,
                    result = result,
                    startedAt = now,
                    endedAt = now,
                    manuallyEdited = true,
                )
            )
            showFeedback("전적 저장됨 (${result.name})")
        }
    }

    private fun showFeedback(message: String) {
        feedbackJob?.cancel()
        uiState.update { it.copy(feedbackMessage = message) }
        feedbackJob = serviceScope.launch {
            delay(FEEDBACK_DURATION_MS)
            uiState.update { it.copy(feedbackMessage = null) }
        }
    }

    private fun openApp() {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        if (launchIntent != null) startActivity(launchIntent)
    }

    private fun moveTo(x: Int, y: Int) {
        val view = composeView ?: return
        if (!view.isAttachedToWindow) return
        layoutParams.x = x
        layoutParams.y = y
        windowManager.updateViewLayout(view, layoutParams)
    }

    private fun clampInsideScreen() {
        val view = composeView ?: return
        val (screenWidth, screenHeight) = screenSize()
        val maxX = (screenWidth - view.width).coerceAtLeast(0)
        val maxY = (screenHeight - view.height).coerceAtLeast(0)
        moveTo(layoutParams.x.coerceIn(0, maxX), layoutParams.y.coerceIn(0, maxY))
    }

    private fun snapToEdge(animate: Boolean) {
        val view = composeView ?: return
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

    private fun startAsForeground() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.overlay_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.overlay_channel_description)
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)

        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(): Notification {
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
            .setContentTitle(getString(R.string.overlay_notification_title))
            .setContentText(getString(R.string.overlay_notification_text))
            .apply { if (openAppIntent != null) setContentIntent(openAppIntent) }
            .addAction(0, getString(R.string.overlay_notification_action_stop), stopPendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "overlay_service"
        private const val NOTIFICATION_ID = 1001
        private const val REQUEST_OPEN_APP = 0
        private const val REQUEST_STOP = 1
        private const val INITIAL_Y_RATIO = 0.04f
        private const val SNAP_DURATION_MS = 250L
        private const val FEEDBACK_DURATION_MS = 2_000L

        const val ACTION_STOP = "com.pokechampions.tracker.core.overlay.action.STOP"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun startIntent(context: Context): Intent = Intent(context, OverlayService::class.java)

        fun stopIntent(context: Context): Intent =
            Intent(context, OverlayService::class.java).setAction(ACTION_STOP)
    }
}

private fun startOfTodayMillis(): Long = Calendar.getInstance().apply {
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis
