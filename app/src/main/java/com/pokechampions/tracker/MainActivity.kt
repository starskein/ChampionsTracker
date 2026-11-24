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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.pokechampions.tracker.core.capture.TrackerService
import com.pokechampions.tracker.core.data.repository.UserPreferencesRepository
import com.pokechampions.tracker.core.designsystem.theme.PokeChampionsTrackerTheme
import com.pokechampions.tracker.core.overlay.OverlayService
import com.pokechampions.tracker.feature.history.HistoryRoute
import com.pokechampions.tracker.feature.onboarding.OnboardingRoute
import com.pokechampions.tracker.feature.settings.SettingsRoute
import com.pokechampions.tracker.feature.stats.StatsRoute
import com.pokechampions.tracker.feature.team.TeamRoute
import com.pokechampions.tracker.feature.tracker.TrackerRoute
import com.pokechampions.tracker.navigation.AppDestination
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var preferencesRepository: UserPreferencesRepository

    private var pendingSaveSnapshots = false

    private val overlayPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (Settings.canDrawOverlays(this)) {
                startOverlayService()
            } else {
                Toast.makeText(this, R.string.overlay_permission_denied, Toast.LENGTH_SHORT).show()
            }
        }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            checkOverlayPermissionAndStart()
        }

    private val captureNotificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            launchScreenCaptureConsent()
        }

    private val screenCaptureLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                ContextCompat.startForegroundService(
                    this,
                    TrackerService.startIntent(
                        context = this,
                        resultCode = result.resultCode,
                        data = data,
                        saveSnapshots = pendingSaveSnapshots,
                    ),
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
                val preferences by preferencesRepository.userPreferences
                    .collectAsStateWithLifecycle(initialValue = null)
                var forceOnboarding by remember { mutableStateOf(false) }

                val prefs = preferences
                if (prefs != null) {
                    if (!prefs.onboardingCompleted || forceOnboarding) {
                        Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                            OnboardingRoute(
                                onFinish = { forceOnboarding = false },
                                modifier = Modifier.padding(innerPadding),
                            )
                        }
                    } else {
                        MainAppScaffold(
                            onStartOverlay = ::onStartOverlayClicked,
                            onStopOverlay = ::stopOverlayService,
                            onStartCapture = ::onStartCaptureClicked,
                            onStopCapture = ::stopCapture,
                            onOpenOnboarding = { forceOnboarding = true },
                        )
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

    private fun checkOverlayPermissionAndStart() {
        if (Settings.canDrawOverlays(this)) {
            startOverlayService()
        } else {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                "package:$packageName".toUri(),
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

    private fun onStartCaptureClicked(saveSnapshots: Boolean) {
        pendingSaveSnapshots = saveSnapshots
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            captureNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            launchScreenCaptureConsent()
        }
    }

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
}

@Composable
private fun MainAppScaffold(
    onStartOverlay: () -> Unit,
    onStopOverlay: () -> Unit,
    onStartCapture: (Boolean) -> Unit,
    onStopCapture: () -> Unit,
    onOpenOnboarding: () -> Unit,
) {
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
                TrackerRoute(
                    onStartOverlay = onStartOverlay,
                    onStopOverlay = onStopOverlay,
                    onStartCapture = onStartCapture,
                    onStopCapture = onStopCapture,
                    onOpenOnboarding = onOpenOnboarding,
                )
            }
            composable(AppDestination.TEAM.route) { TeamRoute() }
            composable(AppDestination.HISTORY.route) { HistoryRoute() }
            composable(AppDestination.STATS.route) { StatsRoute() }
            composable(AppDestination.SETTINGS.route) { SettingsRoute() }
        }
    }
}
