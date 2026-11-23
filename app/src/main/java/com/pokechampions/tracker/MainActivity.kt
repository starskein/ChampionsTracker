package com.pokechampions.tracker

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.pokechampions.tracker.capture.CaptureSession
import com.pokechampions.tracker.capture.CaptureStats
import com.pokechampions.tracker.capture.FrameStore
import com.pokechampions.tracker.capture.TrackerService
import com.pokechampions.tracker.core.designsystem.theme.PokeChampionsTrackerTheme
import com.pokechampions.tracker.feature.history.HistoryRoute
import com.pokechampions.tracker.feature.settings.SettingsRoute
import com.pokechampions.tracker.feature.stats.StatsRoute
import com.pokechampions.tracker.navigation.AppDestination
import com.pokechampions.tracker.overlay.OverlayService
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    /** '다른 앱 위에 표시' 설정 화면에서 돌아오면 권한을 다시 확인 (resultCode는 항상 CANCELED라 신뢰 불가) */
    private val overlayPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (Settings.canDrawOverlays(this)) {
                startOverlayService()
            } else {
                Toast.makeText(this, R.string.overlay_permission_denied, Toast.LENGTH_SHORT).show()
            }
        }

    /** Android 13+ 알림 권한. 거부되어도 서비스는 동작하므로 결과와 관계없이 다음 단계로 진행 */
    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            checkOverlayPermissionAndStart()
        }

    /** 캡처 서비스도 알림으로 통계를 보여주지만, 거부되어도 캡처 자체는 동작하므로 그대로 진행 */
    private val captureNotificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            launchScreenCaptureConsent()
        }

    /** MediaProjection 동의 결과. 토큰은 1회성이므로 받자마자 서비스에 전달 (README 3.2) */
    private val screenCaptureLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                ContextCompat.startForegroundService(
                    this,
                    TrackerService.startIntent(this, result.resultCode, data)
                )
            } else {
                Toast.makeText(this, R.string.capture_permission_denied, Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PokeChampionsTrackerTheme {
                val isRunning by OverlayService.isRunning.collectAsState()
                val captureStats by CaptureSession.stats.collectAsState()
                val navController = rememberNavController()
                val navBackStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = navBackStackEntry?.destination?.route

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    bottomBar = {
                        NavigationBar {
                            AppDestination.entries.forEach { destination ->
                                NavigationBarItem(
                                    selected = currentRoute == destination.route,
                                    onClick = {
                                        navController.navigate(destination.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = { Icon(destination.icon, contentDescription = destination.label) },
                                    label = { Text(destination.label) },
                                )
                            }
                        }
                    },
                ) { innerPadding ->
                    NavHost(
                        navController = navController,
                        startDestination = AppDestination.TRACKER.route,
                        modifier = Modifier.padding(innerPadding),
                    ) {
                        composable(AppDestination.TRACKER.route) {
                            HomeScreen(
                                isOverlayRunning = isRunning,
                                onStartOverlay = ::onStartOverlayClicked,
                                onStopOverlay = ::stopOverlayService,
                                captureStats = captureStats,
                                onStartCapture = ::onStartCaptureClicked,
                                onStopCapture = ::stopCapture,
                            )
                        }
                        composable(AppDestination.HISTORY.route) { HistoryRoute() }
                        composable(AppDestination.STATS.route) { StatsRoute() }
                        composable(AppDestination.SETTINGS.route) { SettingsRoute() }
                    }
                }
            }
        }
    }

    private fun onStartOverlayClicked() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            checkOverlayPermissionAndStart()
        }
    }

    /** 오버레이 권한이 있으면 서비스 실행, 없으면 해당 앱의 '다른 앱 위에 표시' 설정 화면으로 이동 */
    private fun checkOverlayPermissionAndStart() {
        if (Settings.canDrawOverlays(this)) {
            startOverlayService()
        } else {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                "package:$packageName".toUri()
            )
            overlayPermissionLauncher.launch(intent)
        }
    }

    private fun startOverlayService() {
        ContextCompat.startForegroundService(this, OverlayService.startIntent(this))
    }

    private fun stopOverlayService() {
        stopService(OverlayService.startIntent(this))
    }

    // region Capture PoC (Phase 0)

    private fun onStartCaptureClicked() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            captureNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            launchScreenCaptureConsent()
        }
    }

    /**
     * 화면 공유 동의 다이얼로그 표시.
     * Android 14+에서는 '전체 화면'으로 고정: '단일 앱' 공유는 해당 앱이 백그라운드일 때 빈 프레임을 내보내
     * FLAG_SECURE로 인한 검은 화면과 구분하기 어렵기 때문.
     */
    private fun launchScreenCaptureConsent() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            manager.createScreenCaptureIntent()
        }
        screenCaptureLauncher.launch(intent)
    }

    private fun stopCapture() {
        startService(TrackerService.stopIntent(this))
    }

    // endregion
}

@Composable
private fun HomeScreen(
    isOverlayRunning: Boolean,
    onStartOverlay: () -> Unit,
    onStopOverlay: () -> Unit,
    captureStats: CaptureStats,
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.home_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(32.dp))
        StatusChip(isRunning = isOverlayRunning)
        Spacer(Modifier.height(32.dp))

        if (isOverlayRunning) {
            OutlinedButton(onClick = onStopOverlay, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.home_stop_overlay))
            }
        } else {
            Button(
                onClick = onStartOverlay,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors()
            ) {
                Text(stringResource(R.string.home_start_overlay))
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.home_overlay_permission_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }

        Spacer(Modifier.height(32.dp))
        CapturePocCard(stats = captureStats, onStart = onStartCapture, onStop = onStopCapture)
    }
}

@Composable
private fun CapturePocCard(
    stats: CaptureStats,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(isActive = stats.isRunning)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.capture_section_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.capture_section_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (stats.isRunning || stats.analyzedFrames > 0) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(
                        R.string.capture_stats, stats.analyzedFrames, stats.savedFrames, stats.blackFrames
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                if (stats.captureWidth > 0) {
                    Text(
                        text = stringResource(R.string.capture_resolution, stats.captureWidth, stats.captureHeight),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (stats.analyzedFrames > 0) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (stats.blackFrames > 0) {
                            stringResource(R.string.capture_verdict_black, stats.blackFrames)
                        } else {
                            stringResource(R.string.capture_verdict_ok)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (stats.blackFrames > 0) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            if (stats.isRunning) {
                OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.capture_stop))
                }
            } else {
                Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.capture_start))
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.capture_save_location, FrameStore.locationLabel(LocalContext.current)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StatusChip(isRunning: Boolean) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusDot(isActive = isRunning)
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(
                    if (isRunning) R.string.home_status_running else R.string.home_status_stopped
                ),
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
private fun StatusDot(isActive: Boolean) {
    val dotColor by animateColorAsState(
        targetValue = if (isActive) Color(0xFF34C759) else Color(0xFF8E8E93),
        label = "statusDot"
    )
    Box(
        Modifier
            .size(10.dp)
            .background(dotColor, CircleShape)
    )
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenPreview() {
    PokeChampionsTrackerTheme {
        HomeScreen(
            isOverlayRunning = false,
            onStartOverlay = {},
            onStopOverlay = {},
            captureStats = CaptureStats(analyzedFrames = 12, savedFrames = 7, blackFrames = 0),
            onStartCapture = {},
            onStopCapture = {}
        )
    }
}
